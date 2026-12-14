import { describe, expect, it } from "vitest";
import { safeCallbackUrl } from "@/lib/auth/callback-url";

describe("safeCallbackUrl", () => {
  it.each([
    ["/websites", "/websites"],
    ["/reports?tab=pages#top", "/reports?tab=pages#top"],
    ["/", "/"],
  ])("keeps the path %s", (value, expected) => {
    expect(safeCallbackUrl(value)).toBe(expected);
  });

  it.each([
    ["https://evil.example/phish"],
    ["//evil.example/phish"],
    ["/\\evil.example"],
    ["javascript:alert(1)"],
    ["websites"],
    ["/login"],
    [""],
    [undefined],
    [null],
    [["/websites"]],
  ])("falls back to the dashboard for %j", (value) => {
    expect(safeCallbackUrl(value)).toBe("/");
  });
});
