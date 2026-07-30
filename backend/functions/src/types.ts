import { Timestamp } from "firebase-admin/firestore";

/** Platforms Omnipost can publish to. Add new ones here + in platforms/index.ts. */
export const PLATFORMS = ["youtube", "tiktok", "instagram"] as const;
export type Platform = (typeof PLATFORMS)[number];

export function isPlatform(value: unknown): value is Platform {
  return typeof value === "string" && (PLATFORMS as readonly string[]).includes(value);
}

/** users/{uid} */
export interface UserDoc {
  tier: "free" | "pro";
  timezone: string;
  createdAt: Timestamp;
}

/**
 * users/{uid}/accounts/{accountId} — one connected social account.
 *
 * Client-readable. Contains no credentials: security rules can only grant or
 * deny a whole document, so tokens live in a sibling collection the client is
 * never allowed to read. See AccountSecretDoc.
 */
export interface AccountDoc {
  platform: Platform;
  /** The platform's own id for this user/channel (e.g. YouTube channel id, IG user id). */
  platformUserId: string;
  /** Display handle, shown in the app's account picker. */
  handle: string;
  scopes: string[];
  status: "connected" | "needs_reauth" | "revoked";
  connectedAt: Timestamp;
}

/**
 * users/{uid}/accountSecrets/{accountId} — server-only OAuth credentials.
 *
 * Tokens are AES-256-GCM ciphertext, never plaintext (see lib/crypto.ts), and
 * this path is denied to all clients in firestore.rules.
 */
export interface AccountSecretDoc {
  accessTokenEnc: string;
  /** Absent on platforms that issue non-refreshable long-lived tokens. */
  refreshTokenEnc?: string;
  /** When the access token expires. Refresh before publishing if past. */
  expiresAt: Timestamp | null;
}

export type TargetStatus = "pending" | "publishing" | "published" | "failed" | "skipped";

/** One platform destination within a post. */
export interface PostTarget {
  accountId: string;
  platform: Platform;
  status: TargetStatus;
  /** Platform-side id once published (e.g. YouTube video id). */
  remoteId?: string;
  remoteUrl?: string;
  /** Human-readable failure reason, surfaced in the app's queue view. */
  error?: string;
  attempts: number;
}

export type PostStatus =
  | "draft"
  | "scheduled"
  | "publishing"
  | "published"
  | "partially_failed"
  | "failed"
  | "canceled";

/** users/{uid}/posts/{postId} */
export interface PostDoc {
  status: PostStatus;
  scheduledAt: Timestamp;
  /** Cloud Storage object path for the finished video. */
  videoPath: string;
  videoSizeBytes: number;
  videoDurationMs: number;
  /** Content metadata. `title` is only used by platforms that have one (YouTube). */
  title: string;
  caption: string;
  hashtags: string[];
  targets: PostTarget[];
  /** Fully-qualified Cloud Tasks task name, so cancelPost can delete the pending job. */
  taskName: string | null;
  createdAt: Timestamp;
  updatedAt: Timestamp;
}

/** Payload the scheduler hands to the publish worker. */
export interface PublishTaskPayload {
  uid: string;
  postId: string;
}
