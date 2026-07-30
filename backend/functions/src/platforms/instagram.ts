import { META_APP_ID, META_APP_SECRET } from "../config";
import { pollUntil } from "../lib/async";
import { signedVideoUrl } from "../lib/db";
import {
  composeCaption,
  errorFromStatus,
  PublishError,
  type PublishRequest,
  type PublishResult,
  type Publisher,
  type RefreshedTokens,
} from "./types";

const GRAPH = "https://graph.facebook.com/v21.0";

async function graph<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, init);
  if (!res.ok) throw errorFromStatus(res.status, await res.text());
  return (await res.json()) as T;
}

export const instagram: Publisher = {
  platform: "instagram",

  limits: {
    captionMax: 2200,
    maxHashtags: 30,
    maxDurationMs: 15 * 60 * 1000,
    maxSizeBytes: 1024 * 1024 * 1024,
  },

  /**
   * Instagram has no refresh-token grant. Long-lived tokens are extended by
   * exchanging the current one before it expires (~60 days), so the "refresh
   * token" we store is really just the last long-lived access token.
   */
  async refresh(refreshToken: string): Promise<RefreshedTokens> {
    const params = new URLSearchParams({
      grant_type: "fb_exchange_token",
      client_id: META_APP_ID.value(),
      client_secret: META_APP_SECRET.value(),
      fb_exchange_token: refreshToken,
    });

    const json = await graph<{ access_token: string; expires_in?: number }>(
      `${GRAPH}/oauth/access_token?${params}`
    );

    return {
      accessToken: json.access_token,
      refreshToken: json.access_token,
      expiresInSeconds: json.expires_in ?? 60 * 24 * 60 * 60,
    };
  },

  async publish(req: PublishRequest): Promise<PublishResult> {
    const caption = composeCaption(req.caption, req.hashtags, instagram.limits);

    // Instagram pulls the file itself rather than accepting an upload, so the
    // video has to be reachable over public HTTPS for the length of the job.
    const videoUrl = await signedVideoUrl(req.videoPath, 120);
    const igUserId = req.account.platformUserId;

    // Step 1: create the media container.
    const container = await graph<{ id: string }>(
      `${GRAPH}/${igUserId}/media`,
      {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          media_type: "REELS",
          video_url: videoUrl,
          caption,
          access_token: req.accessToken,
        }),
      }
    );

    // Step 2: wait for Instagram to finish downloading and transcoding.
    const ready = await pollUntil(
      async () => {
        const status = await graph<{ status_code: string; status?: string }>(
          `${GRAPH}/${container.id}?fields=status_code,status&access_token=${encodeURIComponent(req.accessToken)}`
        );
        if (status.status_code === "FINISHED" || status.status_code === "ERROR") return status;
        return undefined;
      },
      { intervalMs: 5_000, timeoutMs: 5 * 60_000 }
    );

    if (!ready) {
      throw PublishError.transient("Instagram did not finish processing within 5 minutes");
    }
    if (ready.status_code === "ERROR") {
      throw PublishError.permanent(`Instagram rejected the video: ${ready.status ?? "unknown"}`);
    }

    // Step 3: publish the finished container.
    const published = await graph<{ id: string }>(
      `${GRAPH}/${igUserId}/media_publish`,
      {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          creation_id: container.id,
          access_token: req.accessToken,
        }),
      }
    );

    return {
      remoteId: published.id,
      remoteUrl: `https://www.instagram.com/reel/${published.id}/`,
    };
  },
};
