import { describe, expect, it } from "vitest";
import { uuidv7, UUID_V7 } from "@/lib/uuidv7";

describe("uuidv7", () => {
  it("is a UUIDv7 with the time in its first 48 bits", () => {
    // GIVEN
    const now = Date.UTC(2026, 11, 25, 9, 30);

    // WHEN
    const id = uuidv7(now);

    // THEN
    expect(id).toMatch(UUID_V7);
    expect(parseInt(id.replace(/-/g, "").slice(0, 12), 16)).toBe(now);
  });

  it("is different every time", () => {
    expect(uuidv7(0)).not.toBe(uuidv7(0));
  });

  it("matches the tracking protocol's pattern only for version 7 with the RFC variant", () => {
    expect(UUID_V7.test("0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e")).toBe(true);
    expect(UUID_V7.test("9b2e4c1a-3f5d-4a6b-8c7d-1e2f3a4b5c6d")).toBe(false);
    expect(UUID_V7.test("0193b9e2-6c1d-7c4a-cf2e-6a1d2b3c4d5e")).toBe(false);
    expect(UUID_V7.test(" 0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e")).toBe(false);
  });
});
