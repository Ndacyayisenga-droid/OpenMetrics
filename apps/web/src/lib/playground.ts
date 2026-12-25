import type { TrackingSnippet } from "@/lib/tracking-snippet";
import { uuidv7, UUID_V7 } from "@/lib/uuidv7";

// The testing playground (docs/ARCHITECTURE.md, D6): payload templates, fresh event ids, the code that sends the same
// events, and the tracking endpoint's answer in a shape the page can show. Everything here is pure.

/** One event of a tracking request that was rejected, or accepted with a warning (problem-details.schema.json, EventIssue). */
export interface EventIssue {
  index: number;
  eventId: string | null;
  code: string;
  pointer: string | null;
  detail: string | null;
}

/** What `POST /t/v1/events` answered: a 202 with the accepted count, or problem details with a reason code. */
export interface TrackingResponse {
  status: number;
  /** The reason code of a refused request (`events_rejected` when no event was accepted); null for a 202. */
  code: string | null;
  title: string | null;
  detail: string | null;
  requestId: string | null;
  accepted: number;
  rejected: EventIssue[];
  warnings: EventIssue[];
}

/** The name of the Event Explorer's test event. */
export const TEST_EVENT_NAME = "test_event";

export const PLAYGROUND_TEMPLATES = ["custom", "pageview", "purchase"] as const;
export type PlaygroundTemplate = (typeof PLAYGROUND_TEMPLATES)[number];

/**
 * A request body to start from, with a fresh `event_id`. The page view's URL is on the site's first hostname (a wildcard
 * hostname such as `*.example.com` becomes `www.example.com`), so it passes the hostname check.
 */
export function playgroundTemplate(template: PlaygroundTemplate, hostname: string | undefined, now: number = Date.now()): string {
  const event_id = uuidv7(now);
  const host = (hostname ?? "example.com").replace(/^\*\./, "www.");
  const event =
    template === "pageview"
      ? { event_id, name: "pageview", url: `https://${host}/pricing`, referrer: "https://www.google.com/" }
      : template === "purchase"
        ? { event_id, name: "purchase", properties: { order: "1042" }, revenue: { amount: "49.99", currency: "EUR" } }
        : { event_id, name: "signup", properties: { plan: "pro", seats: 3 } };
  return JSON.stringify({ events: [event] }, null, 2);
}

const EVENT_ID_MEMBER = /("event_id"\s*:\s*")([^"\\]*)(")/g;

/**
 * The body with a new `event_id` for every `event_id` that is a valid UUIDv7, so a body sent again is not dropped as a
 * retry (section 7.4). Only those values change, in the text itself: a missing or malformed id, sent on purpose to see its
 * reason code, stays, and so do numbers JSON.parse would round.
 */
export function refreshEventIds(body: string, now: number = Date.now()): string {
  return body.replace(EVENT_ID_MEMBER, (member, start: string, id: string, end: string) =>
    UUID_V7.test(id) ? `${start}${uuidv7(now)}${end}` : member,
  );
}

type Json = null | boolean | number | string | Json[] | { [key: string]: Json };

const isObject = (value: unknown): value is Record<string, Json> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

/** The events of a body, or null when it is not JSON with an `events` array of objects. */
export function payloadEvents(body: string): Record<string, Json>[] | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(body);
  } catch {
    return null;
  }
  if (!isObject(parsed) || !Array.isArray(parsed.events) || parsed.events.length === 0) return null;
  return parsed.events.every(isObject) ? (parsed.events as Record<string, Json>[]) : null;
}

const indented = (value: Json, by: string) => JSON.stringify(value, null, 2).replace(/\n/g, `\n${by}`);

/** One `window.openmetrics.track(...)` call per custom event; page views are the script's own. */
function trackerCode(events: Record<string, Json>[]): string {
  const lines = ["// The script adds event_id and the page's url to every event."];
  for (const event of events) {
    const name = typeof event.name === "string" ? event.name : "";
    if (name === "pageview") {
      lines.push("// pageview: the script sends it on every page load and single-page-app navigation.");
      continue;
    }
    const args = [JSON.stringify(name)];
    const properties = isObject(event.properties) ? event.properties : undefined;
    const revenue = isObject(event.revenue) ? event.revenue : undefined;
    if (properties || revenue) args.push(indented(properties ?? {}, ""));
    if (revenue) args.push(`{ revenue: ${JSON.stringify(revenue).replace(/,/g, ", ")} }`);
    lines.push(`window.openmetrics.track(${args.join(", ")});`);
  }
  return lines.join("\n");
}

/** The body as a single-quoted shell word. */
const shellQuoted = (text: string) => `'${text.replace(/'/g, `'\\''`)}'`;

/**
 * The code that sends the same events: with the tracking script, as `curl` (like a browser, with the tracking key) and
 * from a Node.js server (with a secret API key and the tracking key). Null when the body has no events to show.
 */
export function playgroundCode(body: string, apiUrl: string, key: string): TrackingSnippet[] | null {
  const events = payloadEvents(body);
  if (!events) return null;
  const url = `${apiUrl}/t/v1/events`;
  const pretty = JSON.stringify({ events }, null, 2);
  return [
    { id: "tracker", label: "JavaScript", code: trackerCode(events) },
    {
      id: "curl",
      label: "cURL",
      code: [
        `curl -X POST "${url}?key=${key}" \\`,
        `  -H "Content-Type: application/json" \\`,
        `  --data ${shellQuoted(pretty)}`,
      ].join("\n"),
    },
    {
      id: "node",
      label: "Node.js",
      code: [
        "// A server sends a new event_id (UUIDv7) per event and the same one on retries.",
        `const response = await fetch("${url}", {`,
        `  method: "POST",`,
        `  headers: {`,
        `    "Content-Type": "application/json",`,
        "    // A secret API key with the events:write scope (API & SDKs).",
        "    Authorization: `Bearer ${process.env.OPENMETRICS_API_KEY}`,",
        `    "X-OM-Key": "${key}",`,
        `  },`,
        `  body: JSON.stringify(${pretty.replace(/\n/g, "\n  ")}),`,
        `});`,
        `console.log(response.status, await response.json());`,
      ].join("\n"),
    },
  ];
}

const text = (value: unknown): string | null => (typeof value === "string" ? value : null);

function issues(value: unknown): EventIssue[] {
  if (!Array.isArray(value)) return [];
  return value.filter(isObject).map((issue) => ({
    index: typeof issue.index === "number" ? issue.index : 0,
    eventId: text(issue.event_id),
    code: text(issue.code) ?? "unknown",
    pointer: text(issue.pointer),
    detail: text(issue.detail),
  }));
}

/** The tracking endpoint's answer: the members of a 202 or of problem details, whatever is missing left empty. */
export function toTrackingResponse(status: number, body: unknown): TrackingResponse {
  const json = isObject(body) ? body : {};
  return {
    status,
    code: status === 202 ? null : (text(json.code) ?? null),
    title: text(json.title),
    detail: text(json.detail),
    requestId: text(json.request_id),
    accepted: typeof json.accepted === "number" ? json.accepted : 0,
    rejected: issues(json.rejected),
    warnings: issues(json.warnings),
  };
}
