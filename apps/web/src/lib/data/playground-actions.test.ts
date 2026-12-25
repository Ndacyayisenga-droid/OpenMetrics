import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { trackingKeys } from "@/mocks/seeds";
import { sendPlaygroundRequest, sendTestEvent } from "@/lib/data/playground-actions";
import { UUID_V7 } from "@/lib/uuidv7";

const incoming = vi.hoisted(() => ({ headers: new Headers() }));
vi.mock("next/headers", () => ({ headers: async () => incoming.headers }));

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const [production, staging] = trackingKeys;
const BODY = JSON.stringify({ events: [{ event_id: "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e", name: "signup" }] });

interface Sent {
  key: string | null;
  contentType: string | null;
  userAgent: string | null;
  forwardedFor: string | null;
  body: string;
}

function capture(status = 202, answer: object = { accepted: 1, rejected: [], warnings: [] }) {
  const sent: Sent[] = [];
  server.use(
    http.post("*/t/v1/events", async ({ request }) => {
      sent.push({
        key: request.headers.get("X-OM-Key"),
        contentType: request.headers.get("Content-Type"),
        userAgent: request.headers.get("User-Agent"),
        forwardedFor: request.headers.get("X-Forwarded-For"),
        body: await request.text(),
      });
      return HttpResponse.json(answer, { status });
    }),
  );
  return sent;
}

describe("sendPlaygroundRequest", () => {
  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "enabled");
    incoming.headers = new Headers({ "user-agent": "Mozilla/5.0 Test", "x-forwarded-for": "203.0.113.7" });
  });

  it("sends the body as written with the production key and the user's browser headers", async () => {
    // GIVEN
    const sent = capture();

    // WHEN
    const result = await sendPlaygroundRequest(SITE, null, `${BODY} `);

    // THEN
    expect(result).toEqual({
      ok: true,
      response: { status: 202, code: null, title: null, detail: null, requestId: null, accepted: 1, rejected: [], warnings: [] },
    });
    expect(sent).toEqual([
      { key: production!.key, contentType: "application/json", userAgent: "Mozilla/5.0 Test", forwardedFor: "203.0.113.7", body: `${BODY} ` },
    ]);
  });

  it("uses the key of the chosen environment", async () => {
    const sent = capture();
    await sendPlaygroundRequest(SITE, "staging", BODY);
    expect(sent[0]?.key).toBe(staging!.key);
  });

  it("sends no forwarding headers the user's request does not have", async () => {
    // GIVEN
    incoming.headers = new Headers();
    const sent = capture();

    // WHEN
    await sendPlaygroundRequest(SITE, null, BODY);

    // THEN
    expect(sent[0]?.forwardedFor).toBeNull();
    expect(sent[0]?.userAgent).not.toBe("Mozilla/5.0 Test");
  });

  it("returns the reason codes of the tracking endpoint's refusal", async () => {
    // GIVEN
    capture(422, {
      code: "events_rejected",
      title: "No event was accepted",
      request_id: "req-1",
      accepted: 0,
      rejected: [{ index: 0, code: "unknown_event", pointer: "/events/0/name", detail: "No schema." }],
      warnings: [],
    });

    // WHEN
    const result = await sendPlaygroundRequest(SITE, null, BODY);

    // THEN
    expect(result).toMatchObject({
      ok: true,
      response: { status: 422, code: "events_rejected", requestId: "req-1", rejected: [{ index: 0, code: "unknown_event" }] },
    });
  });

  it("answers through the mock tracking endpoint with API_MOCKING=enabled", async () => {
    expect(await sendPlaygroundRequest(SITE, null, "{")).toMatchObject({ ok: true, response: { status: 400, code: "invalid_json" } });
  });

  it("refuses an environment without a tracking key without sending anything", async () => {
    const sent = capture();
    expect(await sendPlaygroundRequest(SITE, "development", BODY)).toEqual({ ok: false, error: "playground.noKey" });
    expect(sent).toEqual([]);
  });

  it("fails when the site cannot be read", async () => {
    const sent = capture();
    expect(await sendPlaygroundRequest("not-a-site", null, BODY)).toEqual({ ok: false, error: "playground.sendFailed" });
    expect(sent).toEqual([]);
  });

  it("fails when the tracking endpoint cannot be reached", async () => {
    server.use(http.post("*/t/v1/events", () => HttpResponse.error()));
    expect(await sendPlaygroundRequest(SITE, null, BODY)).toEqual({ ok: false, error: "playground.sendFailed" });
  });
});

describe("sendTestEvent", () => {
  beforeEach(() => vi.stubEnv("API_MOCKING", "enabled"));

  it("sends one test_event with a fresh UUIDv7 to the environment", async () => {
    // GIVEN
    const sent = capture();

    // WHEN
    const result = await sendTestEvent(SITE, "staging");

    // THEN
    expect(result).toMatchObject({ ok: true, response: { status: 202, accepted: 1 } });
    expect(sent[0]?.key).toBe(staging!.key);
    const body = JSON.parse(sent[0]!.body);
    expect(body).toEqual({ events: [{ event_id: expect.stringMatching(UUID_V7), name: "test_event", properties: { source: "event_explorer" } }] });
  });
});
