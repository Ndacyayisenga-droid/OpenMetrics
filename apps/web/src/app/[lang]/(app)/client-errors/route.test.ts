import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetRateLimit } from "@/lib/error-tracking";
import { POST } from "./route";

const DSN = "https://publickey@errors.example.com/42";
const REPORT = { source: "error", type: "TypeError", message: "broken", stack: "TypeError: broken\n    at f (https://web.test/_next/static/chunks/a.js:1:2)" };

const post = (body: string, headers: Record<string, string> = {}) =>
  POST(new Request("http://web.test/client-errors", { method: "POST", body, headers: { "Content-Type": "application/json", ...headers } }));

let sent: Request[] = [];

beforeEach(() => {
  sent = [];
  vi.stubEnv("ERROR_TRACKING_DSN", DSN);
  vi.stubGlobal("fetch", vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    sent.push(new Request(input, init));
    return new Response(null, { status: 200 });
  }));
});

afterEach(() => {
  resetRateLimit();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe("POST /client-errors", () => {
  it("sends the browser error to error tracking from the server", async () => {
    const response = await post(JSON.stringify(REPORT), { "X-Forwarded-For": "203.0.113.7" });

    expect(response.status).toBe(204);
    expect(sent).toHaveLength(1);
    expect(sent[0].url).toBe("https://errors.example.com/api/42/envelope/");
    const body = await sent[0].text();
    expect(body).toContain('"service":"web-browser"');
    expect(body).not.toContain("203.0.113.7");
    expect(sent[0].headers.get("x-forwarded-for")).toBeNull();
  });

  it("refuses a body that is not a report", async () => {
    expect((await post("not json")).status).toBe(400);
    expect((await post(JSON.stringify({ ...REPORT, source: "console" }))).status).toBe(400);
    expect(sent).toHaveLength(0);
  });

  it("refuses a body that is too large", async () => {
    const response = await post(JSON.stringify({ ...REPORT, stack: "s".repeat(100_000) }));

    expect(response.status).toBe(413);
    expect(sent).toHaveLength(0);
  });

  it("accepts and drops reports while error tracking is off", async () => {
    vi.stubEnv("ERROR_TRACKING_DSN", "");

    expect((await post(JSON.stringify(REPORT))).status).toBe(204);
    expect(sent).toHaveLength(0);
  });
});
