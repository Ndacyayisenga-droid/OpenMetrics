import { describe, expect, it } from "vitest";
import { formatNumber, formatPercent, t } from "@/lib/messages";

describe("t", () => {
  it("returns the message for a key", () => {
    expect(t("common.copy")).toBe("Copy");
  });

  it("fills in parameters", () => {
    expect(t("stats.changeLabel", { change: "+12.5%", period: "the previous period" })).toBe("+12.5% compared to the previous period");
  });

  it("keeps placeholders that have no matching parameter", () => {
    expect(t("stats.changeLabel", { other: "x" })).toBe("{change} compared to {period}");
  });
});

describe("number formatting", () => {
  it("formats numbers with thousands separators", () => {
    expect(formatNumber(48750)).toBe("48,750");
  });

  it("formats percentages with one decimal place", () => {
    expect(formatPercent(12.5)).toBe("12.5%");
  });
});
