import { Readable } from "node:stream";
import { TIKTOK_CLIENT_KEY, TIKTOK_CLIENT_SECRET } from "../config";
import { pollUntil } from "../lib/async";
import { videoStream } from "../lib/db";
import {
  composeCaption,
  errorFromStatus,
  PublishError,
  type PublishRequest,
  type PublishResult,
  type Publisher,
  type RefreshedTokens,
} from "./types";

const API = "https://open.tiktokapis.com/v2";

interface TikTokEnvelope<T> {
  data?: T;
  error?: { code?: string; message?: string };
}

/** TikTok returns HTTP 200 with an error object inside the body, so check both. */
async function unwrap<T>(res: Response): Promise<T> {
  if (!res.ok) throw errorFromStatus(res.status, await res.text());
  const json = (await res.json()) as TikTokEnvelope<T>;
  if (json.error && json.error.code && json.error.code !== "ok") {
    throw PublishError.permanent(`TikTok error ${json.error.code}: ${json.error.message ?? ""}`);
  }
  if (!json.data) throw PublishError.transient("TikTok response had no data");
  return json.data;
}

export const tiktok: Publisher = {
  platform: "tiktok",

  limits: {
    captionMax: 2200,
    maxHashtags: 20,
    maxDurationMs: 10 * 60 * 1000,
    maxSizeBytes: 4 * 1024 * 1024 * 1024,
  },

  async refresh(refreshToken: string): Promise<RefreshedTokens> {
    const res = await fetch(`${API}/oauth/token/`, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        client_key: TIKTOK_CLIENT_KEY.value(),
        client_secret: TIKTOK_CLIENT_SECRET.value(),
        grant_type: "refresh_token",
        refresh_token: refreshToken,
      }),
    });

    if (!res.ok) throw errorFromStatus(res.status, await res.text());

    const json = (await res.json()) as {
      access_token: string;
      refresh_token: string;
      expires_in: number;
    };
    return {
      accessToken: json.access_token,
      refreshToken: json.refresh_token,
      expiresInSeconds: json.expires_in,
    };
  },

  async publish(req: PublishRequest): Promise<PublishResult> {
    const title = composeCaption(req.caption, req.hashtags, tiktok.limits);

    // Step 1: initialise. Single-chunk upload — chunk_size equals the whole file.
    const init = await unwrap<{ publish_id: string; upload_url: string }>(
      await fetch(`${API}/post/publish/video/init/`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${req.accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          post_info: {
            title,
            // NOTE: apps that have not passed TikTok's content-posting audit are
            // restricted to SELF_ONLY — the video uploads but only the author
            // can see it. Raise this to PUBLIC_TO_EVERYONE after audit.
            privacy_level: "SELF_ONLY",
            disable_duet: false,
            disable_comment: false,
            disable_stitch: false,
          },
          source_info: {
            source: "FILE_UPLOAD",
            video_size: req.videoSizeBytes,
            chunk_size: req.videoSizeBytes,
            total_chunk_count: 1,
          },
        }),
      })
    );

    // Step 2: upload the bytes to the one-shot URL TikTok handed back.
    const upload = await fetch(init.upload_url, {
      method: "PUT",
      headers: {
        "Content-Type": "video/mp4",
        "Content-Length": String(req.videoSizeBytes),
        "Content-Range": `bytes 0-${req.videoSizeBytes - 1}/${req.videoSizeBytes}`,
      },
      body: Readable.toWeb(videoStream(req.videoPath)) as unknown as ReadableStream,
      duplex: "half",
    } as RequestInit & { duplex: "half" });

    if (!upload.ok) throw errorFromStatus(upload.status, await upload.text());

    // Step 3: TikTok transcodes asynchronously; wait for a terminal status.
    const final = await pollUntil(
      async () => {
        const status = await unwrap<{ status: string; fail_reason?: string; publicaly_available_post_id?: string[] }>(
          await fetch(`${API}/post/publish/status/fetch/`, {
            method: "POST",
            headers: {
              Authorization: `Bearer ${req.accessToken}`,
              "Content-Type": "application/json",
            },
            body: JSON.stringify({ publish_id: init.publish_id }),
          })
        );
        if (status.status === "PUBLISH_COMPLETE" || status.status === "FAILED") return status;
        return undefined;
      },
      { intervalMs: 5_000, timeoutMs: 5 * 60_000 }
    );

    if (!final) {
      throw PublishError.transient("TikTok did not finish processing within 5 minutes");
    }
    if (final.status === "FAILED") {
      throw PublishError.permanent(`TikTok rejected the video: ${final.fail_reason ?? "unknown"}`);
    }

    const postId = final.publicaly_available_post_id?.[0];
    return {
      remoteId: postId ?? init.publish_id,
      remoteUrl: postId ? `https://www.tiktok.com/@${req.account.handle}/video/${postId}` : undefined,
    };
  },
};
