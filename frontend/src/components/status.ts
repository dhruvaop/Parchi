export type Tone = "ok" | "check" | "stop" | "mute";

/** Maps existing parchi / line / payment statuses onto the four visual tones. */
export function toneForStatus(status: string): Tone {
  switch (status) {
    case "FULFILLED":
    case "FINALIZED":
    case "SETTLED":
    case "PAID":
      return "ok";
    case "OUT_OF_STOCK":
    case "CANCELLED":
    case "UNPAID":
      return "stop";
    case "PARTIAL":
    case "DRAFT":
    case "ESTIMATED":
    case "WEIGHING":
    case "MISSING_RATE":
    case "SUBSTITUTED":
      return "check";
    default:
      return "mute";
  }
}
