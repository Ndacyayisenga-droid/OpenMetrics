import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { setLanguage } from "@/lib/data/language-actions";
import { cookieJar } from "@/mocks/cookie-jar";
import { server } from "@/mocks/node";

describe("setLanguage", () => {
  it("stores the language for the user and in this browser's cookie", async () => {
    // GIVEN
    let body: unknown;
    server.use(
      http.patch("*/api/v1/me", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({
          id: "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
          email: "ada@example.com",
          display_name: "Ada Lovelace",
          locale: "de",
          account_management_url: "https://auth.example/users/me",
          created_at: "2026-12-13T09:00:00Z",
        });
      }),
    );

    // WHEN
    const result = await setLanguage("de");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(body).toEqual({ locale: "de" });
    expect(cookieJar.get("om_locale")?.value).toBe("de");
  });

  it("refuses a language the app does not have without calling the API", async () => {
    let called = false;
    server.use(http.patch("*/api/v1/me", () => ((called = true), HttpResponse.json({}))));

    expect(await setLanguage("fr")).toEqual({ ok: false, error: "language.failed" });
    expect(called).toBe(false);
    expect(cookieJar.get("om_locale")).toBeUndefined();
  });

  it("keeps the cookie unchanged when the API refuses", async () => {
    server.use(http.patch("*/api/v1/me", () => HttpResponse.json({ code: "internal_error" }, { status: 500 })));

    expect(await setLanguage("de")).toEqual({ ok: false, error: "language.failed" });
    expect(cookieJar.get("om_locale")).toBeUndefined();
  });
});
