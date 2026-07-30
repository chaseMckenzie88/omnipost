# Omnipost

Record or import a video, edit it, write one caption, pick your platforms, choose a
time — Omnipost posts it everywhere on schedule. Metricool-style dashboard: per-platform
analytics, a queue of what's going out and when, and a cancel button on anything pending.

## Status

| Piece | State |
|---|---|
| Firebase backend — scheduling + publishing | **Written, typechecks, never run** |
| OAuth connect flows (`users/{uid}/accounts`) | Not started — **required before anything can publish** |
| Android app (Kotlin) | **Dashboard + queue + new-post flow written, never compiled** — see `android/README.md` |
| Marketing website | Not started |
| iOS app (Swift) | Not started — blocked on Mac access |
| Subscriptions (RevenueCat + Superwall), Singular | Not started |
| Analytics ingestion for the dashboard | Not started |

Nothing here has been deployed or executed against a real platform API. The publish
paths are written from each platform's documented contract; treat the first live run
of each as the real test.

## How scheduling works

Scheduling has to survive the app being closed and the phone being off, so nothing
about it runs on the device:

1. The app uploads the finished video to Cloud Storage under `users/{uid}/videos/`.
2. It calls `schedulePost`, which validates the post, writes it to Firestore, and
   creates a **Cloud Task** with `scheduleTime` set to the requested moment.
3. At that moment Cloud Tasks POSTs to `publishWorker`, which publishes to every
   selected platform and records each one's outcome independently.
4. `cancelPost` deletes the pending task and marks the post canceled.

Per-target status is what makes partial failure survivable: if YouTube succeeds and
TikTok 503s, the post is `partially_failed`, and the retry skips YouTube rather than
double-posting to it.

## Layout

```
backend/
  firebase.json, firestore.rules, storage.rules, firestore.indexes.json
  scripts/setup-queue.sh          one-time Cloud Tasks queue creation
  functions/src/
    index.ts                      exported functions
    config.ts                     region, limits, secret declarations
    types.ts                      Firestore document shapes
    api/posts.ts                  schedulePost / cancelPost callables
    workers/publish.ts            the Cloud Tasks target
    platforms/                    one Publisher per platform + shared contract
    lib/                          db refs, token encryption, refresh, task queue
```

## Setup

```bash
npm install -g firebase-tools
cd backend/functions && npm install

# 32-byte hex key for token encryption
node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"
firebase functions:secrets:set TOKEN_ENC_KEY

# shared secret so only Cloud Tasks can invoke the worker
node -e "console.log(require('crypto').randomBytes(32).toString('base64url'))"
firebase functions:secrets:set WORKER_SECRET

# per-platform OAuth credentials
firebase functions:secrets:set GOOGLE_CLIENT_ID      # and GOOGLE_CLIENT_SECRET
firebase functions:secrets:set TIKTOK_CLIENT_KEY     # and TIKTOK_CLIENT_SECRET
firebase functions:secrets:set META_APP_ID           # and META_APP_SECRET

bash scripts/setup-queue.sh <gcp-project-id>
cd backend && firebase deploy
```

## The part that will actually gate launch

Not the code — the platform approvals. Each has its own review process, and until
you pass it your uploads are restricted:

- **YouTube** — unaudited projects can only create private videos, and the upload
  endpoint has a hard daily quota. `youtube.ts` sets `privacyStatus: "private"`;
  change it only after audit.
- **TikTok** — the Content Posting API requires audit; before it, `privacy_level`
  must be `SELF_ONLY`. `tiktok.ts` reflects this.
- **Instagram** — Reels publishing needs a Business/Creator account linked to a
  Facebook Page, plus App Review. The Graph API also fetches the video from a
  public URL rather than accepting an upload, which is why `instagram.ts` mints a
  short-lived signed Storage URL.

These terms change often. Verify each against current docs before building UI that
promises it, and start the applications early — they're the long pole.

## Known gaps in what's written

- **No OAuth flows yet.** `accounts` / `accountSecrets` documents have a defined
  shape but nothing creates them, so publishing cannot run end to end.
- **Token encryption uses one app-wide key.** Fine to start; move to Cloud KMS
  before launch if you want rotation without re-encrypting every document.
- **No analytics ingestion.** The dashboard's per-platform stats need a separate
  scheduled job pulling insights from each platform.
- **No subscription/entitlement checks.** Free-tier limits aren't enforced anywhere.
