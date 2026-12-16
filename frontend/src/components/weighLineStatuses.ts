/** Weigh-in line statuses the shopkeeper can set. SUBSTITUTED needs a substitute item and a note. */
export const WEIGH_LINE_STATUSES = ["FULFILLED", "PARTIAL", "OUT_OF_STOCK", "SUBSTITUTED"] as const;

export type WeighLineStatus = (typeof WEIGH_LINE_STATUSES)[number];
