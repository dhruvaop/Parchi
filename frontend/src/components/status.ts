import type { MessageKey, Messages } from "@/i18n";

export type Tone = "ok" | "check" | "stop" | "mute";

export const KNOWN_STATUSES = [
  "FULFILLED",
  "FINALIZED",
  "SETTLED",
  "OUT_OF_STOCK",
  "CANCELLED",
  "PARTIAL",
  "DRAFT",
  "ESTIMATED",
  "WEIGHING",
  "MISSING_RATE",
  "SUBSTITUTED",
] as const;

export type KnownStatus = (typeof KNOWN_STATUSES)[number];

const ORDER_LABEL: Partial<Record<KnownStatus, MessageKey>> = {
  DRAFT: "statusDraft",
  ESTIMATED: "statusEstimated",
  WEIGHING: "statusWeighing",
  FINALIZED: "statusFinalized",
  SETTLED: "statusFinalized",
  CANCELLED: "statusCancelled",
};

export function isKnownStatus(status: string): status is KnownStatus {
  return (KNOWN_STATUSES as readonly string[]).includes(status);
}

/** Maps a known parchi, line, or udhaar status onto the four visual tones. */
export function toneForStatus(status: KnownStatus): Tone {
  switch (status) {
    case "FULFILLED":
    case "FINALIZED":
    case "SETTLED":
      return "ok";
    case "OUT_OF_STOCK":
    case "CANCELLED":
      return "stop";
    case "PARTIAL":
    case "DRAFT":
    case "ESTIMATED":
    case "WEIGHING":
    case "MISSING_RATE":
    case "SUBSTITUTED":
      return "check";
    default: {
      const exhaustive: never = status;
      return exhaustive;
    }
  }
}

export function toneOf(status: string): Tone {
  return isKnownStatus(status) ? toneForStatus(status) : "mute";
}

/** Translated label for an order status. Unknown codes stay as plain text. */
export function statusLabel(status: string, t: Messages): string {
  if (!isKnownStatus(status)) return status;
  const key = ORDER_LABEL[status];
  return key ? t[key] : status;
}
