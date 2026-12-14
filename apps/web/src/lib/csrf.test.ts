import { describe, expect, it } from "vitest";
import { isSameOriginRequest } from "@/lib/csrf";

const headers = (init: Record<string, string>) => new Headers(init);

describe("isSameOriginRequest", () => {
  it("allows safe methods from anywhere", () => {
    for (const method of ["GET", "HEAD", "OPTIONS", "get"]) {
      expect(isSameOriginRequest(method, headers({ origin: "https://evil.example" }))).toBe(true);
    }
  });

  it("trusts fetch metadata when the browser sends it", () => {
    expect(isSameOriginRequest("POST", headers({ "sec-fetch-site": "same-origin" }))).toBe(true);
    expect(isSameOriginRequest("POST", headers({ "sec-fetch-site": "same-site", origin: "http://localhost:3000", host: "localhost:3000" }))).toBe(false);
    expect(isSameOriginRequest("DELETE", headers({ "sec-fetch-site": "none" }))).toBe(false);
  });

  it("compares the Origin host with the request host otherwise", () => {
    expect(isSameOriginRequest("POST", headers({ origin: "http://localhost:3000", host: "localhost:3000" }))).toBe(true);
    expect(isSameOriginRequest("POST", headers({ origin: "http://localhost:3001", host: "localhost:3000" }))).toBe(false);
    expect(isSameOriginRequest("PUT", headers({ origin: "https://evil.example", host: "localhost:3000" }))).toBe(false);
  });

  it("uses the forwarded host behind a reverse proxy", () => {
    const behindProxy = { origin: "https://app.example.com", host: "web:3000", "x-forwarded-host": "app.example.com" };

    expect(isSameOriginRequest("POST", headers(behindProxy))).toBe(true);
    expect(isSameOriginRequest("POST", headers({ ...behindProxy, origin: "https://evil.example" }))).toBe(false);
  });

  it("refuses a missing, opaque or malformed Origin", () => {
    expect(isSameOriginRequest("POST", headers({ host: "localhost:3000" }))).toBe(false);
    expect(isSameOriginRequest("POST", headers({ origin: "null", host: "localhost:3000" }))).toBe(false);
    expect(isSameOriginRequest("PATCH", headers({ origin: "not a url", host: "localhost:3000" }))).toBe(false);
  });
});
