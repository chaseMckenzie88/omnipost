import { defineSecret, defineString } from "firebase-functions/params";

/**
 * Region for both Functions and the Cloud Tasks queue. These must match, or
 * task enqueue will fail to resolve the worker URL.
 */
export const REGION = "us-central1";

/** Cloud Tasks queue that holds pending publish jobs. Created by scripts/setup-queue.sh. */
export const PUBLISH_QUEUE = "omnipost-publish";

/** Max platforms a single post may fan out to. Guards against runaway task payloads. */
export const MAX_TARGETS_PER_POST = 6;

/** How far ahead a post may be scheduled. Cloud Tasks caps schedule time at 30 days. */
export const MAX_SCHEDULE_DAYS = 30;

/** Publishing is retried this many times per target before it is marked failed. */
export const MAX_ATTEMPTS_PER_TARGET = 3;

// --- Secrets (set via `firebase functions:secrets:set NAME`) -----------------

/** 32-byte hex key for AES-256-GCM encryption of stored OAuth tokens. */
export const TOKEN_ENC_KEY = defineSecret("TOKEN_ENC_KEY");

/** Shared secret the publish worker requires, so only Cloud Tasks can invoke it. */
export const WORKER_SECRET = defineSecret("WORKER_SECRET");

export const GOOGLE_CLIENT_ID = defineSecret("GOOGLE_CLIENT_ID");
export const GOOGLE_CLIENT_SECRET = defineSecret("GOOGLE_CLIENT_SECRET");
export const TIKTOK_CLIENT_KEY = defineSecret("TIKTOK_CLIENT_KEY");
export const TIKTOK_CLIENT_SECRET = defineSecret("TIKTOK_CLIENT_SECRET");
export const META_APP_ID = defineSecret("META_APP_ID");
export const META_APP_SECRET = defineSecret("META_APP_SECRET");

/** GCP project id — used to build the Cloud Tasks queue path and worker URL. */
export const PROJECT_ID = defineString("GCLOUD_PROJECT_ID", {
  description: "GCP project id, e.g. omnipost-prod",
});
