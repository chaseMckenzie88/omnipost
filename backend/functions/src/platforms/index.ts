import type { Platform } from "../types";
import { instagram } from "./instagram";
import { tiktok } from "./tiktok";
import { youtube } from "./youtube";
import type { Publisher } from "./types";

const REGISTRY: Record<Platform, Publisher> = {
  youtube,
  tiktok,
  instagram,
};

export function publisherFor(platform: Platform): Publisher {
  return REGISTRY[platform];
}

export * from "./types";
