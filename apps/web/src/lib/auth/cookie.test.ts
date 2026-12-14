import { describe, expect, it } from "vitest";
import { isSessionCookiePart, sessionCookieNames, sessionCookieParts } from "@/lib/auth/cookie";

describe("sessionCookieParts", () => {
  it("keeps a small session in one cookie", () => {
    expect(sessionCookieParts("authjs.session-token", "abc")).toEqual([{ name: "authjs.session-token", value: "abc" }]);
  });

  it("splits a large session into numbered chunks, as Auth.js does", () => {
    const value = "x".repeat(9000);
    const parts = sessionCookieParts("authjs.session-token", value);

    expect(parts.map((part) => part.name)).toEqual(["authjs.session-token.0", "authjs.session-token.1", "authjs.session-token.2"]);
    expect(parts.every((part) => part.value.length <= 3936)).toBe(true);
    expect(parts.map((part) => part.value).join("")).toBe(value);
  });
});

describe("isSessionCookiePart", () => {
  it("recognises the cookie and its chunks only", () => {
    expect(isSessionCookiePart("authjs.session-token", "authjs.session-token")).toBe(true);
    expect(isSessionCookiePart("authjs.session-token.3", "authjs.session-token")).toBe(true);
    expect(isSessionCookiePart("authjs.session-tokenX", "authjs.session-token")).toBe(false);
    expect(isSessionCookiePart("authjs.csrf-token", "authjs.session-token")).toBe(false);
    expect(isSessionCookiePart("authjs.session-token.", "authjs.session-token")).toBe(false);
    expect(isSessionCookiePart("authjs.session-token.1a", "authjs.session-token")).toBe(false);
    expect(isSessionCookiePart("authjsXsession-token.0", "authjs.session-token")).toBe(false);
  });
});

describe("sessionCookieNames", () => {
  it("expects the __Secure- cookie on HTTPS and the plain one on HTTP", () => {
    expect(sessionCookieNames("https", "")[0]).toBe("__Secure-authjs.session-token");
    expect(sessionCookieNames("http", "")[0]).toBe("authjs.session-token");
    expect(sessionCookieNames("http", "https://app.open-metrics.com")[0]).toBe("__Secure-authjs.session-token");
  });
});
