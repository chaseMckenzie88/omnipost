import { Readable } from "node:stream";
import { GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET } from "../config";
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

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const UPLOAD_URL =
  "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status";

export const youtube: Publisher = {
  platform: "youtube",

  limits: {
    titleMax: 100,
    captionMax: 5000,
    maxHashtags: 15,
    maxDurationMs: 12 * 60 * 60 * 1000,
    maxSizeBytes: 256 * 1024 * 1024 * 1024,
  },

  async refresh(refreshToken: string): Promise<RefreshedTokens> {
    const res = await fetch(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        client_id: GOOGLE_CLIENT_ID.value(),
        client_secret: GOOGLE_CLIENT_SECRET.value(),
        refresh_token: refreshToken,
        grant_type: "refresh_token",
      }),
    });

    if (!res.ok) throw errorFromStatus(res.status, await res.text());

    const json = (await res.json()) as { access_token: string; expires_in: number };
    return { accessToken: json.access_token, expiresInSeconds: json.expires_in };
  },

  async publish(req: PublishRequest): Promise<PublishResult> {
    const description = composeCaption(req.caption, req.hashtags, youtube.limits);
    const title = (req.title || req.caption || "Untitled").slice(0, 100);

    // Step 1: open a resumable session. YouTube replies with an upload URL in
    // the Location header rather than accepting bytes on this request.
    const init = await fetch(UPLOAD_URL, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${req.accessToken}`,
        "Content-Type": "application/json",
        "X-Upload-Content-Type": "video/mp4",
        "X-Upload-Content-Length": String(req.videoSizeBytes),
      },
      body: JSON.stringify({
        snippet: {
          title,
          description,
          tags: req.hashtags.map((t) => t.replace(/^#/, "")).slice(0, 15),
        },
        // NOTE: apps that have not passed YouTube API audit can only create
        // private videos — uploads will succeed but stay unlisted to the world.
        // Flip this to "public" only once the project is audited.
        status: { privacyStatus: "private", selfDeclaredMadeForKids: false },
      }),
    });

    if (!init.ok) throw errorFromStatus(init.status, await init.text());

    const uploadUrl = init.headers.get("location");
    if (!uploadUrl) {
      throw PublishError.transient("YouTube did not return a resumable upload URL");
    }

    // Step 2: stream the bytes. Streaming rather than buffering keeps a large
    // video from having to fit in the function's memory all at once.
    const upload = await fetch(uploadUrl, {
      method: "PUT",
      headers: {
        Authorization: `Bearer ${req.accessToken}`,
        "Content-Type": "video/mp4",
        "Content-Length": String(req.videoSizeBytes),
      },
      body: Readable.toWeb(videoStream(req.videoPath)) as unknown as ReadableStream,
      duplex: "half",
    } as RequestInit & { duplex: "half" });

    if (!upload.ok) throw errorFromStatus(upload.status, await upload.text());

    const video = (await upload.json()) as { id?: string };
    if (!video.id) throw PublishError.transient("YouTube upload returned no video id");

    return {
      remoteId: video.id,
      remoteUrl: `https://www.youtube.com/watch?v=${video.id}`,
    };
  },
};
