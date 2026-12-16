import { describe, expect, it } from "vitest";
import { WEIGH_LINE_STATUSES } from "./weighLineStatuses";

describe("weigh-in line statuses", () => {
  it("includes substituted", () => {
    expect(WEIGH_LINE_STATUSES).toContain("SUBSTITUTED");
    expect(WEIGH_LINE_STATUSES).toEqual(["FULFILLED", "PARTIAL", "OUT_OF_STOCK", "SUBSTITUTED"]);
  });
});
