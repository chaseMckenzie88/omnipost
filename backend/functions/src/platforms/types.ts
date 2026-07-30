import type { AccountDoc, Platform } from "../types";

export interface StoredAccount extends AccountDoc {
  id: string;
}

export interface PublishRequest {
  uid: string;
  postId: string;
  /** Cloud Storage path of the finished video. */
  videoPath: string;
  videoSizeBytes: number;
  title: string;
  caption: string;
  hashtags: string[];
  account: StoredAccount;
  /** Already refreshed and valid — publishers must not refresh it themselves. */
  accessToken: string;
}

export interface PublishResult {
  remoteId: string;
  remoteUrl?: string;
}

export interface RefreshedTokens {
  accessToken: string;
  /** Omit to keep the existing stored refresh token. */
  refreshToken?: string;
  /** Seconds until the new access token expires. */
  expiresInSeconds: number;
}

export interface PlatformLimits {
  titleMax?: number;
  captionMax: number;
  maxHashtags: number;
  maxDurationMs: number;
  maxSizeBytes: number;
}

export interface Publisher {
  platform: Platform;
  limits: PlatformLimits;
  /** Exchanges the stored refresh token for a fresh access token. */
  refresh(refreshToken: string): Promise<RefreshedTokens>;
  publish(req: PublishRequest): Promise<PublishResult>;
}

/**
 * Publishing failure with an explicit retry decision.
 *
 * This distinction matters: retrying a permanent failure (revoked token, video
 * too long, caption rejected) just burns quota against APIs that already
 * rate-limit us hard, while giving up on a transient 503 loses the user's post.
 */
export class PublishError extends Error {
  constructor(
    message: string,
    readonly retryable: boolean,
    override readonly cause?: unknown
  ) {
    super(message);
    this.name = "PublishError";
  }

  static permanent(message: string, cause?: unknown): PublishError {
    return new PublishError(message, false, cause);
  }

  static transient(message: string, cause?: unknown): PublishError {
    return new PublishError(message, true, cause);
  }
}

/** 429 and 5xx are worth retrying; other 4xx mean the request itself is wrong. */
export function errorFromStatus(status: number, body: string): PublishError {
  const message = `HTTP ${status}: ${body.slice(0, 500)}`;
  if (status === 429 || status >= 500) return PublishError.transient(message);
  if (status === 401 || status === 403) {
    return PublishError.permanent(`authorization rejected — ${message}`);
  }
  return PublishError.permanent(message);
}

/** Builds the caption a platform actually receives, with hashtags appended. */
export function composeCaption(
  caption: string,
  hashtags: string[],
  limits: PlatformLimits
): string {
  const tags = hashtags
    .slice(0, limits.maxHashtags)
    .map((t) => (t.startsWith("#") ? t : `#${t}`));
  const full = tags.length ? `${caption}\n\n${tags.join(" ")}` : caption;
  return full.length > limits.captionMax ? full.slice(0, limits.captionMax) : full;
}
