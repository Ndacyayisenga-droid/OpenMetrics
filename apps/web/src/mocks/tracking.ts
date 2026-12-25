import { http, HttpResponse } from "msw";
import { trackingKeys } from "@/mocks/seeds";

// A stand-in for the tracking endpoint `POST /t/v1/events` with API_MOCKING=enabled (`pnpm dev`, the tests): the
// request checks and the first per-event checks of the backend (TrackingController, EventValidator), in their order and
// with their reason codes and pointers. Schemas, hostnames, personal data and limits are the backend's alone.

const MEMBERS = new Set(["event_id", "name", "url", "referrer", "timestamp", "schema_version", "revenue", "properties", "context"]);
const UUID_V7 = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$/;
const EVENT_NAME = /^[A-Za-z0-9_.:-]{1,120}$/;
const HTTP_URL = /^[Hh][Tt][Tt][Pp][Ss]?:\/\/\S+$/;

interface Issue {
  index: number;
  event_id?: string;
  code: string;
  pointer: string;
  detail: string;
}

const problem = (status: number, code: string, title: string, detail: string, extra: object = {}) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title, status, code, detail, request_id: "mock", ...extra },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const isObject = (value: unknown): value is Record<string, unknown> => typeof value === "object" && value !== null && !Array.isArray(value);

/** The first problem of one event, or undefined when the mock accepts it. */
export function eventIssue(event: unknown, index: number): Issue | undefined {
  const at = (member: string) => `/events/${index}${member ? `/${member}` : ""}`;
  const issue = (code: string, member: string, detail: string): Issue => ({
    index,
    ...(isObject(event) && typeof event.event_id === "string" && UUID_V7.test(event.event_id) ? { event_id: event.event_id } : {}),
    code,
    pointer: at(member),
    detail,
  });
  if (!isObject(event)) return issue("invalid_event", "", "An event must be a JSON object.");
  const unknown = Object.keys(event).find((member) => !MEMBERS.has(member));
  if (unknown !== undefined) return issue("invalid_event", unknown, "Unknown member.");
  if (event.event_id === undefined) return issue("invalid_event", "event_id", "event_id is required.");
  if (typeof event.event_id !== "string" || !UUID_V7.test(event.event_id)) {
    return issue("invalid_event_id", "event_id", "event_id must be a UUIDv7.");
  }
  if (event.name === undefined) return issue("invalid_event", "name", "name is required.");
  if (typeof event.name !== "string" || !EVENT_NAME.test(event.name)) {
    return issue("invalid_event_name", "name", "name must be 1 to 120 characters from A-Z, a-z, 0-9 and _ . : -");
  }
  if (event.url !== undefined && (typeof event.url !== "string" || !HTTP_URL.test(event.url))) {
    return issue("invalid_event", "url", "url must be an absolute http or https URL.");
  }
  if (event.name === "pageview" && event.url === undefined) return issue("invalid_event_name", "url", "A pageview needs a url.");
  if (event.properties !== undefined && !isObject(event.properties)) {
    return issue("invalid_event", "properties", "properties must be an object.");
  }
  return undefined;
}

export const trackingHandler = http.post("*/t/v1/events", async ({ request }) => {
  const key = new URL(request.url).searchParams.get("key") || request.headers.get("X-OM-Key");
  if (!key) return problem(401, "missing_key", "Tracking key is missing", "Send the site's tracking key in the key query parameter or the X-OM-Key header.");
  if (!trackingKeys.some((candidate) => candidate.key === key)) {
    return problem(401, "invalid_key", "Tracking key is not valid", "The key is unknown, was rotated or belongs to a deleted site.");
  }
  let body: unknown;
  try {
    body = JSON.parse(await request.text());
  } catch {
    return problem(400, "invalid_json", "Request body is not valid JSON", "The body could not be parsed as JSON.");
  }
  if (!isObject(body) || Object.keys(body).length !== 1 || !Array.isArray(body.events) || body.events.length === 0) {
    return problem(400, "invalid_request", "Request does not match the tracking protocol", "The body must be an object with one member, events: an array of 1 to 100 events.");
  }
  if (body.events.length > 100) {
    return problem(413, "batch_too_large", "Too many events in one request", `The request has ${body.events.length} events; at most 100 are allowed.`);
  }
  const rejected = body.events.flatMap((event, index) => eventIssue(event, index) ?? []);
  const accepted = body.events.length - rejected.length;
  if (accepted === 0) {
    return problem(422, "events_rejected", "No event was accepted", "Every event of the request was rejected; see rejected.", {
      accepted: 0,
      rejected,
      warnings: [],
    });
  }
  return HttpResponse.json({ accepted, rejected, warnings: [] }, { status: 202 });
});
