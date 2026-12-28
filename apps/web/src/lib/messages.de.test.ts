import { afterEach, describe, expect, it } from "vitest";
import { setBrowserLocale } from "@/lib/i18n/browser-locale";
import { LOCALES } from "@/lib/i18n/locales";
import { catalogues, formatDateTime, formatNumber, formatPercent, messages, t, translate, type MessageKey } from "@/lib/messages";

const keys = Object.keys(messages) as MessageKey[];
const placeholders = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).sort();

describe("the catalogues", () => {
  it.each(LOCALES)("has every key, and no other, in %s", (locale) => {
    expect(Object.keys(catalogues[locale]).sort()).toEqual([...keys].sort());
  });

  it.each(LOCALES)("has a text for every key in %s, with the same placeholders as the English one", (locale) => {
    const problems = keys.filter((key) => {
      const text = catalogues[locale][key];
      return (messages[key].trim() !== "" && text.trim() === "") || placeholders(text).join() !== placeholders(messages[key]).join();
    });
    expect(problems).toEqual([]);
  });

  it("addresses the user formally in German", () => {
    const informal = keys.filter((key) => /\b(du|dich|dir|dein|deine|deinen|deinem|deiner)\b/i.test(catalogues.de[key]));
    expect(informal).toEqual([]);
  });
});

describe("t and the formatters in the browser", () => {
  afterEach(() => setBrowserLocale("en"));

  it("use English until the page's language is set", () => {
    expect(t("nav.settings")).toBe("Settings");
    expect(formatNumber(1234.5)).toBe("1,234.5");
  });

  it("use the page's language once LocaleProvider set it", () => {
    setBrowserLocale("de");

    expect(t("nav.settings")).toBe("Einstellungen");
    expect(t("onboarding.added", { name: "Shop" })).toBe(translate("de", "onboarding.added", { name: "Shop" }));
    expect(formatNumber(1234.5)).toBe("1.234,5");
    expect(formatPercent(12.5)).toBe("12,5\u00a0%");
    expect(formatDateTime("2026-12-13T09:33:12Z")).toMatch(/^13\. Dez\.?,? 09:33:12$/);
  });
});
