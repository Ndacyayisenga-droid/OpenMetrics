import { describe, expect, it } from "vitest";
import { negotiateLocale, toLocale } from "@/lib/i18n/locales";

describe("toLocale", () => {
  it.each([
    ["de", "de"],
    ["de-AT", "de"],
    ["DE_ch", "de"],
    ["en-GB", "en"],
    ["fr", null],
    ["", null],
    [null, null],
  ])("maps %s to %s", (tag, locale) => {
    expect(toLocale(tag)).toBe(locale);
  });
});

describe("negotiateLocale", () => {
  it.each([
    ["de-CH, de;q=0.9, en;q=0.8", "de"],
    ["fr-FR, fr;q=0.9, de;q=0.7, en;q=0.5", "de"],
    ["en;q=0.5, de;q=0.8", "de"],
    ["de;q=0, en", "en"],
    ["fr, it", "en"],
    ["*", "en"],
    ["", "en"],
    [null, "en"],
  ])("picks the preferred language the app has from %j", (header, locale) => {
    expect(negotiateLocale(header)).toBe(locale);
  });
});
