import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import {
  MAX_SCHEDULE_DAYS,
  MAX_TARGETS_PER_POST,
  REGION,
  WORKER_SECRET,
} from "../config";
import { accountsRef, postRef, postsRef } from "../lib/db";
import { cancelPublish, enqueuePublish } from "../lib/tasks";
import { publisherFor } from "../platforms";
import type { AccountDoc, PostDoc, PostTarget } from "../types";

interface SchedulePostInput {
  videoPath: string;
  videoSizeBytes: number;
  videoDurationMs: number;
  title?: string;
  caption?: string;
  hashtags?: string[];
  accountIds: string[];
  scheduledAtMs: number;
}

/**
 * Validates a composed post, writes it, and enqueues the publish job.
 *
 * The Cloud Task is created last and its name written back, so a post can never
 * end up scheduled in Firestore with no job behind it. The reverse ordering
 * would risk a job firing against a post that was never committed.
 */
export const schedulePost = onCall<SchedulePostInput>(
  { region: REGION, secrets: [WORKER_SECRET] },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in to schedule a post.");

    const input = request.data;
    const scheduledAt = new Date(input.scheduledAtMs);

    if (!input.videoPath || !input.videoPath.startsWith(`users/${uid}/`)) {
      throw new HttpsError("invalid-argument", "videoPath must be inside your own storage.");
    }
    if (Number.isNaN(scheduledAt.getTime()) || scheduledAt.getTime() <= Date.now()) {
      throw new HttpsError("invalid-argument", "Pick a time in the future.");
    }

    const maxAhead = Date.now() + MAX_SCHEDULE_DAYS * 24 * 60 * 60 * 1000;
    if (scheduledAt.getTime() > maxAhead) {
      throw new HttpsError(
        "invalid-argument",
        `Posts can be scheduled up to ${MAX_SCHEDULE_DAYS} days ahead.`
      );
    }

    const accountIds = [...new Set(input.accountIds ?? [])];
    if (accountIds.length === 0) {
      throw new HttpsError("invalid-argument", "Choose at least one platform.");
    }
    if (accountIds.length > MAX_TARGETS_PER_POST) {
      throw new HttpsError(
        "invalid-argument",
        `A post can go to at most ${MAX_TARGETS_PER_POST} accounts.`
      );
    }

    const targets = await buildTargets(uid, accountIds, input);

    const now = FieldValue.serverTimestamp() as Timestamp;
    const doc: PostDoc = {
      status: "scheduled",
      scheduledAt: Timestamp.fromDate(scheduledAt),
      videoPath: input.videoPath,
      videoSizeBytes: input.videoSizeBytes,
      videoDurationMs: input.videoDurationMs,
      title: input.title ?? "",
      caption: input.caption ?? "",
      hashtags: input.hashtags ?? [],
      targets,
      taskName: null,
      createdAt: now,
      updatedAt: now,
    };

    const ref = postsRef(uid).doc();
    await ref.set(doc);

    try {
      const taskName = await enqueuePublish({ uid, postId: ref.id }, scheduledAt);
      await ref.update({ taskName });
      return { postId: ref.id, scheduledAt: scheduledAt.toISOString() };
    } catch (err) {
      // No job means this post would sit as "scheduled" forever. Fail loudly and
      // leave it as a draft the user can retry from.
      await ref.update({ status: "draft", updatedAt: FieldValue.serverTimestamp() });
      throw new HttpsError("internal", "Could not schedule the post. Try again.", err);
    }
  }
);

async function buildTargets(
  uid: string,
  accountIds: string[],
  input: SchedulePostInput
): Promise<PostTarget[]> {
  const snaps = await accountsRef(uid).where("__name__", "in", accountIds).get();

  if (snaps.size !== accountIds.length) {
    throw new HttpsError("not-found", "One of the selected accounts no longer exists.");
  }

  return snaps.docs.map((snap) => {
    const account = snap.data() as AccountDoc;

    if (account.status !== "connected") {
      throw new HttpsError(
        "failed-precondition",
        `Reconnect your ${account.platform} account before scheduling.`
      );
    }

    const limits = publisherFor(account.platform).limits;
    if (input.videoDurationMs > limits.maxDurationMs) {
      throw new HttpsError(
        "invalid-argument",
        `Video is too long for ${account.platform} (max ${Math.round(limits.maxDurationMs / 60000)} min).`
      );
    }
    if (input.videoSizeBytes > limits.maxSizeBytes) {
      throw new HttpsError("invalid-argument", `Video is too large for ${account.platform}.`);
    }

    return {
      accountId: snap.id,
      platform: account.platform,
      status: "pending" as const,
      attempts: 0,
    };
  });
}

/**
 * Cancels a scheduled post — the "cancel" button in the queue view.
 *
 * Only posts that have not started publishing can be canceled; once a platform
 * upload is in flight there is nothing to call back.
 */
export const cancelPost = onCall<{ postId: string }>(
  { region: REGION },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in to cancel a post.");

    const ref = postRef(uid, request.data.postId);
    const snap = await ref.get();
    const post = snap.data();

    if (!post) throw new HttpsError("not-found", "That post no longer exists.");
    if (post.status !== "scheduled" && post.status !== "draft") {
      throw new HttpsError(
        "failed-precondition",
        `This post is already ${post.status.replace("_", " ")} and can't be canceled.`
      );
    }

    if (post.taskName) await cancelPublish(post.taskName);

    await ref.update({
      status: "canceled",
      taskName: null,
      updatedAt: FieldValue.serverTimestamp(),
    });

    return { postId: request.data.postId, status: "canceled" };
  }
);
