#!/usr/bin/env bash
# Creates the Cloud Tasks queue that holds pending publish jobs.
# Run once per environment, after `gcloud auth login` and setting PROJECT.
set -euo pipefail

PROJECT="${1:?usage: setup-queue.sh <gcp-project-id> [region]}"
REGION="${2:-us-central1}"
QUEUE="omnipost-publish"

gcloud services enable cloudtasks.googleapis.com --project "$PROJECT"

# max-attempts covers transient platform outages. The worker itself refuses to
# re-publish a target that already succeeded, so retries can't double-post.
gcloud tasks queues create "$QUEUE" \
  --project "$PROJECT" \
  --location "$REGION" \
  --max-attempts=5 \
  --min-backoff=30s \
  --max-backoff=1h \
  --max-concurrent-dispatches=50 \
  || echo "queue $QUEUE already exists — leaving its config alone"

echo "done. queue: projects/$PROJECT/locations/$REGION/queues/$QUEUE"
