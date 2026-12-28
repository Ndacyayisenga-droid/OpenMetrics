// @vitest-environment node
import { describe, expect, it, vi } from "vitest";
import { backendUrl, callBackend, createBackendClient, SLOW_CALL_MS } from "@/lib/api/backend";
import { parseApiErrorDigest } from "@/lib/api/errors";

const SITE_ID = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

function problem(status: number, code: string, extra: Record<string, unknown> = {}) {
  return new Response(
    JSON.stringify({ type: `https://docs.open-metrics.com/problems/${code}`, title: `Title of ${code}`, status, code, ...extra }),
    { status, headers: { "Content-Type": "application/problem+json" } },
  );
}

function setup(respond: (request: Request) => Response | Promise<Response>, getAccessToken?: () => string | undefined) {
  const fetch = vi.fn(async (request: Request) => respond(request));
  const log = { warn: vi.fn(), error: vi.fn() };
  const client = createBackendClient({ baseUrl: "http://backend.test", fetch, getAccessToken, log });
  const getSite = () => callBackend(client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id: SITE_ID } } }));
  return { fetch, log, getSite };
}

const digestOf = (error: unknown) => parseApiErrorDigest((error as { digest?: string }).digest);

describe("createBackendClient and callBackend", () => {
  it("sends the user's access token and returns the data", async () => {
    const { fetch, log, getSite } = setup(() => Response.json({ id: SITE_ID }), () => "access-1");

    await expect(getSite()).resolves.toEqual({ id: SITE_ID });
    expect(fetch.mock.calls[0][0].headers.get("Authorization")).toBe("Bearer access-1");
    expect(log.warn).not.toHaveBeenCalled();
    expect(log.error).not.toHaveBeenCalled();
  });

  it("logs a successful call that took a second or more, with its duration and path template only", async () => {
    vi.useFakeTimers({ toFake: ["performance"] });
    try {
      const slow = setup(async () => {
        vi.advanceTimersByTime(SLOW_CALL_MS + 234);
        return Response.json({ id: SITE_ID });
      });
      await slow.getSite();
      expect(slow.log.warn).toHaveBeenCalledWith(`Backend GET /api/v1/sites/{site_id} → 200 took ${SLOW_CALL_MS + 234} ms`);

      const fast = setup(async () => {
        vi.advanceTimersByTime(SLOW_CALL_MS - 1);
        return Response.json({ id: SITE_ID });
      });
      await fast.getSite();
      expect(fast.log.warn).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it("sends no Authorization header without a token", async () => {
    const { fetch, getSite } = setup(() => Response.json({ id: SITE_ID }), () => undefined);

    await getSite();
    expect(fetch.mock.calls[0][0].headers.has("Authorization")).toBe(false);
  });

  it("turns a problem-details response into an error naming its reason code and request id", async () => {
    const { log, getSite } = setup(() => problem(404, "not_found", { request_id: "req-123", detail: "No site with this id." }));

    const error = await getSite().catch((e: unknown) => e);

    expect(error).toMatchObject({ name: "ApiError", status: 404, code: "not_found" });
    expect(digestOf(error)).toEqual({ code: "not_found", reference: "req-123" });
    expect(log.warn).toHaveBeenCalledWith(
      'Backend GET /api/v1/sites/{site_id} → 404: not_found "Title of not_found" detail="No site with this id." request_id=req-123',
    );
  });

  it("logs server errors as errors, and counts the field errors of a validation failure", async () => {
    const fields = Array.from({ length: 7 }, (_, i) => ({ pointer: `/field${i}`, code: "required" }));
    const server = setup(() => problem(500, "internal_error", { request_id: "req-500" }));
    const validation = setup(() => problem(422, "validation_failed", { errors: fields }));

    await server.getSite().catch(() => undefined);
    await validation.getSite().catch(() => undefined);

    expect(server.log.error).toHaveBeenCalledWith(expect.stringContaining("→ 500: internal_error"));
    expect(validation.log.warn.mock.calls[0][0]).toContain("field_errors=7");
  });

  it("handles an error response without problem details, using the X-Request-Id header", async () => {
    const { log, getSite } = setup(() => new Response("<html>Bad gateway</html>", { status: 502, headers: { "Content-Type": "text/html", "X-Request-Id": "req-502" } }));

    const error = await getSite().catch((e: unknown) => e);

    expect(digestOf(error)).toEqual({ code: "unknown", reference: "req-502" });
    expect(log.error).toHaveBeenCalledWith("Backend GET /api/v1/sites/{site_id} → 502: no problem details (text/html) request_id=req-502");
  });

  it("sends the user to sign in again when the backend refuses the token", async () => {
    const { getSite } = setup(() => problem(401, "unauthenticated"));

    const error = await getSite().catch((e: unknown) => e);

    expect((error as { digest?: string }).digest).toMatch(/^NEXT_REDIRECT;replace;\/login\?error=SessionExpired;/);
  });

  it("sends a member without two-factor authentication to set it up, and other refusals to the error page", async () => {
    const mfa = await setup(() => problem(403, "mfa_required")).getSite().catch((e: unknown) => e);
    const forbidden = await setup(() => problem(403, "forbidden")).getSite().catch((e: unknown) => e);

    expect((mfa as { digest?: string }).digest).toMatch(/^NEXT_REDIRECT;replace;\/mfa-required;/);
    expect(digestOf(forbidden)?.code).toBe("forbidden");
  });

  it("sends a user who has not accepted the current terms to accept them", async () => {
    const terms = await setup(() => problem(403, "terms_not_accepted")).getSite().catch((e: unknown) => e);

    expect((terms as { digest?: string }).digest).toMatch(/^NEXT_REDIRECT;replace;\/terms;/);
  });

  it("reports an unreachable backend as backend_unreachable", async () => {
    const { log, getSite } = setup(() => {
      throw new TypeError("fetch failed");
    });

    const error = await getSite().catch((e: unknown) => e);

    expect(error).toMatchObject({ message: "The backend could not be reached" });
    expect(digestOf(error)?.code).toBe("backend_unreachable");
    expect(log.error).toHaveBeenCalledWith("Backend GET /api/v1/sites/{site_id} failed: fetch failed");
  });
});

describe("backendUrl", () => {
  it("uses BACKEND_URL", () => {
    expect(backendUrl({ BACKEND_URL: "https://api.example.com" })).toBe("https://api.example.com");
  });

  it("falls back to the local backend in development", () => {
    expect(backendUrl({ NODE_ENV: "development" })).toBe("http://localhost:8080");
  });

  it("refuses to guess in production", () => {
    expect(() => backendUrl({ NODE_ENV: "production" })).toThrow("BACKEND_URL is not set");
  });
});
