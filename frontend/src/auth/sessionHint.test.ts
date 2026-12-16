import { describe, expect, it } from "vitest";
import { shouldRefreshSession } from "./sessionHint";

describe("anonymous session restore", () => {
  it("does not refresh when there is no session hint", () => {
    expect(shouldRefreshSession(null)).toBe(false);
    expect(shouldRefreshSession("")).toBe(false);
    expect(shouldRefreshSession("   ")).toBe(false);
    expect(shouldRefreshSession("token")).toBe(true);
  });
});
