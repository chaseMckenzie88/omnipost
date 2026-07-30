import { FieldValue } from "firebase-admin/firestore";
import { logger } from "firebase-functions";
import { onRequest } from "firebase-functions/v2/https";
import {
  MAX_ATTEMPTS_PER_TARGET,
  REGION,
  TOKEN_ENC_KEY,
  WORKER_SECRET,
  GOOGLE_CLIENT_ID,
  GOOGLE_CLIENT_SECRET,
  TIKTOK_CLIENT_KEY,
  TIKTOK_CLIENT_SECRET,
  META_APP_ID,
  META_APP_SECRET,
} from "../config";
import { secretMatches } from "../lib/crypto";
import { accountsRef, postRef } from "../lib/db";
import { getValidAccessToken } from "../lib/tokens";
import { publisherFor } from "../platforms";
import { PublishError, type StoredAccount } from "../platforms/types";
import type { AccountDoc, PostDoc, PostStatus, PostTarget, PublishTaskPayload } from "../types";

/**
 * Fired by Cloud Tasks at a post's scheduled time.
 *
 * Publishes to every target platform in one invocation and records each
 * target's outcome as it completes. Targets already marked `published` are
 * skipped, which is what makes the whole handler safe to re-run — Cloud Tasks
 * retries on any non-2xx response, and without that check a retry triggered by
 * one failing platform would double-post to the ones that had succeeded.
 */
export const publishWorker = onRequest(
  {
    region: REGION,
    timeoutSeconds: 1800,
    memory: "2GiB",
    // Publishing is the only place tokens are decrypted, so this is the only
    // function that needs the platform credentials.
    secrets: [
      TOKEN_ENC_KEY,
      WORKER_SECRET,
      GOOGLE_CLIENT_ID,
      GOOGLE_CLIENT_SECRET,
      TIKTOK_CLIENT_KEY,
      TIKTOK_CLIENT_SECRET,
      META_APP_ID,
      META_APP_SECRET,
    ],
  },
  async (request, response) => {
    if (!secretMatches(request.get("X-Omnipost-Worker-Secret"), WORKER_SECRET.value())) {
      logger.warn("publishWorker called without a valid worker secret");
      response.status(403).send("forbidden");
      return;
    }

    const { uid, postId } = request.body as PublishTaskPayload;
    if (!uid || !postId) {
      // Malformed payload will never become valid — 200 so Tasks stops retrying.
      logger.error("publishWorker got a malformed payload", { body: request.body });
      response.status(200).send("dropped: malformed payload");
      return;
    }

    const ref = postRef(uid, postId);
    const snap = await ref.get();
    const post = snap.data();

    if (!post) {
      logger.warn("publishWorker: post no longer exists", { uid, postId });
      response.status(200).send("dropped: post deleted");
      return;
    }

    if (post.status === "canceled" || post.status === "published") {
      logger.info("publishWorker: nothing to do", { uid, postId, status: post.status });
      response.status(200).send(`skipped: ${post.status}`);
      return;
    }

    await ref.update({ status: "publishing", updatedAt: FieldValue.serverTimestamp() });

    let shouldRetry = false;

    for (const [index, target] of post.targets.entries()) {
      if (target.status === "published" || target.status === "skipped") continue;
      if (target.attempts >= MAX_ATTEMPTS_PER_TARGET) continue;

      await patchTarget(uid, postId, index, { status: "publishing" });

      try {
        const result = await publishOne(uid, postId, post, target);
        await patchTarget(
          uid,
          postId,
          index,
          {
            status: "published",
            remoteId: result.remoteId,
            remoteUrl: result.remoteUrl,
            attempts: target.attempts + 1,
          },
          { clearError: true }
        );
        logger.info("published", { uid, postId, platform: target.platform });
      } catch (err) {
        const attempts = target.attempts + 1;
        const retryable = err instanceof PublishError ? err.retryable : true;
        const exhausted = attempts >= MAX_ATTEMPTS_PER_TARGET;
        const willRetry = retryable && !exhausted;

        await patchTarget(uid, postId, index, {
          status: willRetry ? "pending" : "failed",
          error: err instanceof Error ? err.message : String(err),
          attempts,
        });

        if (willRetry) shouldRetry = true;
        logger.error("publish failed", {
          uid,
          postId,
          platform: target.platform,
          attempts,
          willRetry,
          error: err instanceof Error ? err.message : String(err),
        });
      }
    }

    const finalStatus = await settlePostStatus(uid, postId);

    if (shouldRetry) {
      // Non-2xx tells Cloud Tasks to retry with its configured backoff. The
      // already-published targets are skipped on the next pass.
      response.status(503).send(`retry pending; status=${finalStatus}`);
      return;
    }
    response.status(200).send(finalStatus);
  }
);

async function publishOne(uid: string, postId: string, post: PostDoc, target: PostTarget) {
  const accountSnap = await accountsRef(uid).doc(target.accountId).get();
  const accountData = accountSnap.data() as AccountDoc | undefined;

  if (!accountData) {
    throw PublishError.permanent(`connected account ${target.accountId} no longer exists`);
  }
  if (accountData.status === "revoked") {
    throw PublishError.permanent(`${target.platform} account access was revoked`);
  }

  const account: StoredAccount = { ...accountData, id: accountSnap.id };
  const accessToken = await getValidAccessToken(uid, account);

  return publisherFor(target.platform).publish({
    uid,
    postId,
    videoPath: post.videoPath,
    videoSizeBytes: post.videoSizeBytes,
    title: post.title,
    caption: post.caption,
    hashtags: post.hashtags,
    account,
    accessToken,
  });
}

/**
 * Rewrites one entry of the `targets` array in a transaction.
 *
 * Firestore cannot update an array element by index, so the array is read,
 * patched, and written back atomically.
 */
async function patchTarget(
  uid: string,
  postId: string,
  index: number,
  patch: Partial<PostTarget>,
  opts: { clearError?: boolean } = {}
): Promise<void> {
  const ref = postRef(uid, postId);
  await ref.firestore.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const post = snap.data();
    if (!post) return;

    const targets = [...post.targets];
    const current = targets[index];
    if (!current) return;

    const next: PostTarget = { ...current, ...patch };
    // FieldValue.delete() has no meaning inside an array element, so a stale
    // error from a previous attempt has to be dropped from the object itself.
    if (opts.clearError) delete next.error;

    targets[index] = next;
    tx.update(ref, { targets, updatedAt: FieldValue.serverTimestamp() });
  });
}

/** Derives the post's overall status from its targets once the pass is done. */
async function settlePostStatus(uid: string, postId: string): Promise<PostStatus> {
  const ref = postRef(uid, postId);
  let resolved: PostStatus = "publishing";

  await ref.firestore.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const post = snap.data();
    if (!post) return;

    const active = post.targets.filter((t) => t.status !== "skipped");
    const published = active.filter((t) => t.status === "published").length;
    const failed = active.filter((t) => t.status === "failed").length;

    if (published === active.length) resolved = "published";
    else if (failed === active.length) resolved = "failed";
    else if (published > 0 && published + failed === active.length) resolved = "partially_failed";
    else resolved = "publishing";

    tx.update(ref, {
      status: resolved,
      taskName: resolved === "publishing" ? post.taskName : null,
      updatedAt: FieldValue.serverTimestamp(),
    });
  });

  return resolved;
}
