import { initializeApp } from "firebase-admin/app";

initializeApp();

// Client-facing callables.
export { schedulePost, cancelPost } from "./api/posts";

// Invoked only by Cloud Tasks, guarded by a shared secret header.
export { publishWorker } from "./workers/publish";
