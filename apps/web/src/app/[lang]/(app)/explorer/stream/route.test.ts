import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const session = vi.hoisted(() => ({ token: "access-token" as string | null }));
vi.mock("@/lib/auth/session", () => ({ getAccessToken: async () => session.token }));

import { NO_FILTERS } from "@/lib/explorer-filters";
import { streamQuery } from "@/lib/explorer-stream";
import { GET } from "./route";

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const request = (query: string, signal?: AbortSignal) => new Request(`http://web.test/explorer/stream?${query}`, { signal });

describe("streamQuery", () => {
  it.each([
    [`site=${SITE}`, { site: SITE, environment: null, eventName: null, filters: NO_FILTERS }],
    [`site=${SITE}&environment=staging&event_name=signup.done`, { site: SITE, environment: "staging", eventName: "signup.done", filters: NO_FILTERS }],
    [`site=${SITE}&environment=&event_name=`, { site: SITE, environment: null, eventName: null, filters: NO_FILTERS }],
    [
      `site=${SITE}&path=%2Fdocs&country=DE&property=plan%3Apro`,
      { site: SITE, environment: null, eventName: null, filters: { path: "/docs", country: "DE", property: "plan:pro", window: "7d" } },
    ],
  ])("reads %s", (query, expected) => {
    expect(streamQuery(new URL(`http://web.test/?${query}`))).toEqual(expected);
  });

  it.each([
    "",
    "site=not-a-site",
    `site=${SITE}/../admin`,
    `site=${SITE}&environment=Staging`,
    `site=${SITE}&environment=${"a".repeat(33)}`,
    `site=${SITE}&event_name=sign%20up`,
    `site=${SITE}&event_name=${"a".repeat(121)}`,
    `site=${SITE}&country=Germany`,
    `site=${SITE}&property=no-colon`,
  ])("refuses %s", (query) => {
    expect(streamQuery(new URL(`http://web.test/?${query}`))).toBeNull();
  });
});

describe("GET /explorer/stream", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "");
    vi.stubEnv("BACKEND_URL", "http://backend.test");
    vi.stubGlobal("fetch", fetchMock);
    vi.spyOn(console, "warn").mockImplementation(() => {});
    vi.spyOn(console, "error").mockImplementation(() => {});
    session.token = "access-token";
    fetchMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("passes the backend's stream through with the user's token, which the browser never sees", async () => {
    // GIVEN
    fetchMock.mockResolvedValue(new Response(": connected\n\n", { headers: { "Content-Type": "text/event-stream" } }));

    // WHEN
    const response = await GET(request(`site=${SITE}&environment=staging&event_name=signup&country=DE`));

    // THEN
    const [url, init] = fetchMock.mock.calls[0];
    expect(String(url)).toBe(`http://backend.test/api/v1/sites/${SITE}/events/stream?environment=staging&event_name=signup&country=DE`);
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer access-token");
    expect(new Headers(init?.headers).get("Accept")).toBe("text/event-stream");
    expect(init?.signal).toBeInstanceOf(AbortSignal);
    expect(response.status).toBe(200);
    expect(response.headers.get("Content-Type")).toBe("text/event-stream; charset=utf-8");
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(response.headers.get("X-Accel-Buffering")).toBe("no");
    expect(await response.text()).toBe(": connected\n\n");
  });

  it("refuses an invalid query without calling the backend", async () => {
    const response = await GET(request("site=nope"));
    expect(response.status).toBe(400);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("answers 401 without a session token", async () => {
    session.token = null;
    expect((await GET(request(`site=${SITE}`))).status).toBe(401);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("passes the backend's refusals on, with Retry-After and without their body", async () => {
    // GIVEN
    fetchMock.mockResolvedValueOnce(
      new Response('{"code":"rate_limited"}', { status: 429, headers: { "Retry-After": "30" } }),
    );
    fetchMock.mockResolvedValueOnce(new Response('{"code":"not_found"}', { status: 404 }));
    fetchMock.mockResolvedValueOnce(new Response("down", { status: 503 }));

    // WHEN
    const limited = await GET(request(`site=${SITE}`));
    const missing = await GET(request(`site=${SITE}`));
    const down = await GET(request(`site=${SITE}`));

    // THEN
    expect([limited.status, missing.status, down.status]).toEqual([429, 404, 503]);
    expect(limited.headers.get("Retry-After")).toBe("30");
    expect(await missing.text()).toBe("");
    expect(console.warn).toHaveBeenCalledWith("Backend GET /api/v1/sites/{site_id}/events/stream → 429");
    expect(console.error).toHaveBeenCalledWith("Backend GET /api/v1/sites/{site_id}/events/stream → 503");
  });

  it("answers 502 when the backend cannot be reached", async () => {
    fetchMock.mockRejectedValue(new TypeError("fetch failed"));
    expect((await GET(request(`site=${SITE}`))).status).toBe(502);
    expect(console.error).toHaveBeenCalledWith("Backend GET /api/v1/sites/{site_id}/events/stream failed: fetch failed");
  });

  it("answers the generated stream when the API is mocked", async () => {
    // GIVEN
    vi.stubEnv("API_MOCKING", "enabled");
    const controller = new AbortController();

    // WHEN
    const response = await GET(request(`site=${SITE}`, controller.signal));
    const reader = response.body!.getReader();
    const first = new TextDecoder().decode((await reader.read()).value);
    controller.abort();

    // THEN
    expect(response.headers.get("Content-Type")).toBe("text/event-stream; charset=utf-8");
    expect(first).toBe(": connected\n\n");
    expect((await reader.read()).done).toBe(true);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
