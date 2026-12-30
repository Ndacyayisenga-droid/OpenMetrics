import { afterEach, describe, expect, it, vi } from "vitest";
import {
  BROWSER_LIMITS,
  browserEnvelope,
  envelope,
  errorTrackingEnabled,
  MAX_EVENTS_PER_MINUTE,
  parseBrowserReport,
  parseDsn,
  reportBrowserError,
  reportRequestError,
  resetRateLimit,
  scrub,
} from "./error-tracking";

const DSN = "https://publickey@errors.example.com/42";
const context = { routePath: "/app/(app)/websites/[siteId]/settings", routeType: "render" };

function parsed(body: string) {
  const [header, item, payload] = body.trimEnd().split("\n");
  return { header: JSON.parse(header), item: JSON.parse(item), event: JSON.parse(payload), payload };
}

afterEach(() => {
  resetRateLimit();
  vi.restoreAllMocks();
});

describe("parseDsn", () => {
  it("builds the envelope endpoint and key", () => {
    expect(parseDsn(DSN)).toEqual({ endpoint: "https://errors.example.com/api/42/envelope/", publicKey: "publickey" });
    expect(parseDsn("http://k@host:9000/sub/path/7")).toEqual({
      endpoint: "http://host:9000/sub/path/api/7/envelope/",
      publicKey: "k",
    });
  });

  it("turns error tracking off for a missing or broken DSN", () => {
    expect(parseDsn(undefined)).toBeUndefined();
    expect(parseDsn("")).toBeUndefined();
    expect(parseDsn("not a url")).toBeUndefined();
    expect(parseDsn("https://errors.example.com/42")).toBeUndefined();
    expect(parseDsn("ftp://k@errors.example.com/42")).toBeUndefined();
  });
});

describe("scrub", () => {
  it("removes email and IP addresses but keeps times", () => {
    expect(scrub("user jane.doe@example.org from 203.0.113.7 at 12:30:15")).toBe("user [email] from [ip] at 12:30:15");
    expect(scrub("peer 2001:db8::1 and ::ffff:192.0.2.1 and fe80:0:0:0:0:0:0:1")).toBe(
      "peer [ip] and [ip] and [ip]",
    );
  });
});

describe("envelope", () => {
  it("holds the scrubbed error, its causes and the route, and nothing about the visitor", () => {
    const cause = new Error("connect ECONNREFUSED 10.0.0.5:8080");
    const error = Object.assign(new Error("Loading failed for ops@example.com", { cause }), { digest: "123" });
    const body = envelope(error, { method: "GET" }, context, {
      ERROR_TRACKING_ENVIRONMENT: "production",
      ERROR_TRACKING_RELEASE: "1.2.3",
    });
    const { header, item, event, payload } = parsed(body);

    expect(header.event_id).toBe(event.event_id);
    expect(item).toEqual({ type: "event", length: new TextEncoder().encode(payload).length });
    expect(event).toMatchObject({
      platform: "node",
      level: "error",
      environment: "production",
      release: "1.2.3",
      message: { formatted: "Loading failed for [email]" },
      tags: { service: "web", route_path: context.routePath, route_type: "render", method: "GET", digest: "123" },
    });
    expect(event.exception.values.map((value: { value: string }) => value.value)).toEqual([
      "connect ECONNREFUSED [ip]:8080",
      "Loading failed for [email]",
    ]);
    expect(event.exception.values[1].stacktrace.frames.length).toBeGreaterThan(0);
    expect(event).not.toHaveProperty("user");
    expect(event).not.toHaveProperty("request");
    expect(event).not.toHaveProperty("server_name");
  });

  it("reports thrown values that are not errors", () => {
    const { event } = parsed(envelope("plain failure", { method: "POST" }, context, {}));
    expect(event.environment).toBe("development");
    expect(event).not.toHaveProperty("release");
    expect(event.exception.values).toEqual([{ type: "Error", value: "plain failure" }]);
  });
});

describe("reportRequestError", () => {
  it("sends nothing while no DSN is set", async () => {
    const send = vi.fn<typeof fetch>();
    await reportRequestError(new Error("x"), { method: "GET" }, context, {}, send);
    expect(send).not.toHaveBeenCalled();
  });

  it("posts the envelope with the client key and no request headers", async () => {
    const send = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 200 }));
    await reportRequestError(new Error("boom"), { method: "GET" }, context, { ERROR_TRACKING_DSN: DSN }, send);

    expect(send).toHaveBeenCalledOnce();
    const [url, init] = send.mock.calls[0];
    expect(url).toBe("https://errors.example.com/api/42/envelope/");
    expect(init?.method).toBe("POST");
    expect(init?.headers).toEqual({
      "Content-Type": "application/x-sentry-envelope",
      "X-Sentry-Auth": "Sentry sentry_version=7, sentry_client=openmetrics.web/1, sentry_key=publickey",
    });
    expect(parsed(String(init?.body)).event.message.formatted).toBe("boom");
  });

  it("never throws when the tracker fails, and logs a warning", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    const env = { ERROR_TRACKING_DSN: DSN };
    await reportRequestError(new Error("a"), { method: "GET" }, context, env, vi.fn<typeof fetch>().mockRejectedValue(new Error("down")));
    await reportRequestError(new Error("b"), { method: "GET" }, context, env, vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 429 })));
    expect(warn).toHaveBeenCalledTimes(2);
    expect(warn.mock.calls[1][0]).toContain("429");
  });

  it("sends at most the per-minute limit", async () => {
    const send = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 200 }));
    for (let i = 0; i < MAX_EVENTS_PER_MINUTE + 5; i++) {
      await reportRequestError(new Error(`e${i}`), { method: "GET" }, context, { ERROR_TRACKING_DSN: DSN }, send);
    }
    expect(send).toHaveBeenCalledTimes(MAX_EVENTS_PER_MINUTE);
  });
});

describe("browser errors", () => {
  const CHROME_STACK = [
    "TypeError: Cannot read properties of undefined (reading 'rows')",
    "    at render (https://app.example.com/_next/static/chunks/app/page-1a2b.js?v=3:12:345)",
    "    at https://app.example.com/_next/static/chunks/framework.js:1:99",
  ].join("\n");
  const FIREFOX_STACK = "render@https://app.example.com/_next/static/chunks/page.js:12:345\n@https://cdn.example.org/x.js:1:2";

  it("accepts a report with the fields the dashboard sends, and refuses anything else", () => {
    const report = { source: "error", type: "TypeError", message: "broken", stack: CHROME_STACK };
    expect(parseBrowserReport(report)).toEqual(report);
    expect(parseBrowserReport({ ...report, stack: undefined, extra: "ignored" })).toEqual({ source: "error", type: "TypeError", message: "broken" });
    for (const refused of [
      null,
      [],
      "broken",
      { ...report, source: "console" },
      { ...report, type: "" },
      { ...report, type: "T".repeat(BROWSER_LIMITS.type + 1) },
      { ...report, message: 42 },
      { ...report, message: "m".repeat(BROWSER_LIMITS.message + 1) },
      { ...report, stack: "s".repeat(BROWSER_LIMITS.stack + 1) },
    ]) {
      expect(parseBrowserReport(refused)).toBeUndefined();
    }
  });

  it("sends the scrubbed message and the frames by path, without origins or query strings", () => {
    const body = browserEnvelope(
      { source: "unhandledrejection", type: "TypeError", message: "No site for ada@example.com at 10.0.0.1", stack: CHROME_STACK },
      { ERROR_TRACKING_ENVIRONMENT: "staging", ERROR_TRACKING_RELEASE: "abc123" },
      new Date("2026-12-30T10:00:00Z"),
    );
    const { event, payload } = parsed(body);

    expect(event).toMatchObject({
      platform: "javascript",
      logger: "browser",
      environment: "staging",
      release: "abc123",
      message: { formatted: "No site for [email] at [ip]" },
      tags: { service: "web-browser", source: "unhandledrejection" },
    });
    expect(event.exception.values[0].stacktrace.frames).toEqual([
      { function: "?", filename: "/_next/static/chunks/framework.js", lineno: 1, colno: 99, in_app: true },
      { function: "render", filename: "/_next/static/chunks/app/page-1a2b.js", lineno: 12, colno: 345, in_app: true },
    ]);
    expect(payload).not.toContain("app.example.com");
    expect(payload).not.toContain("v=3");
  });

  it("reads Firefox and Safari stacks", () => {
    const { event } = parsed(browserEnvelope({ source: "error", type: "Error", message: "x", stack: FIREFOX_STACK }, {}));

    expect(event.exception.values[0].stacktrace.frames).toEqual([
      { function: "?", filename: "/x.js", lineno: 1, colno: 2, in_app: false },
      { function: "render", filename: "/_next/static/chunks/page.js", lineno: 12, colno: 345, in_app: true },
    ]);
  });

  it("sends nothing without a DSN, and shares the rate limit with server errors", async () => {
    const send = vi.fn(async () => new Response(null, { status: 200 }));
    const report = { source: "error" as const, type: "Error", message: "x" };

    await reportBrowserError(report, {}, send);
    expect(send).not.toHaveBeenCalled();

    for (let i = 0; i < MAX_EVENTS_PER_MINUTE; i++) {
      await reportRequestError(new Error("server"), { method: "GET" }, context, { ERROR_TRACKING_DSN: DSN }, send);
    }
    await reportBrowserError(report, { ERROR_TRACKING_DSN: DSN }, send);
    expect(send).toHaveBeenCalledTimes(MAX_EVENTS_PER_MINUTE);
    expect(errorTrackingEnabled({ ERROR_TRACKING_DSN: DSN })).toBe(true);
    expect(errorTrackingEnabled({})).toBe(false);
  });
});
