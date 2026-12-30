import { BROWSER_LIMITS } from "@/lib/browser-errors";

/**
 * Server errors of the web app, sent to the same Sentry-compatible project as the backend's (docs/operations.md,
 * "Error tracking"), from src/instrumentation.ts's onRequestError and from src/proxy.ts, whose errors Next.js does not
 * pass to onRequestError. Off while ERROR_TRACKING_DSN is unset.
 *
 * An event holds the scrubbed error message, its cause chain with stack frames, the route pattern (for example
 * /app/(app)/websites/[siteId]/settings), the route type and the HTTP method. It never holds the request's path or
 * query string, headers, cookies, a user or an IP address (docs/ARCHITECTURE.md section 15.2).
 *
 * Browser errors of the dashboard come through this server (src/app/[lang]/(app)/client-errors/route.ts, sent by
 * src/lib/browser-errors.ts): the browser posts the error's type, message and stack here, and the server sends the
 * event, so the error tracker never sees the dashboard user's address. They share the rate limit with server errors.
 */

/** Where envelopes go and the key that identifies the client. */
export interface Dsn {
  endpoint: string;
  publicKey: string;
}

/** What Next.js tells onRequestError about the request and route; only the route fields are used. */
export interface RequestErrorContext {
  routePath: string;
  routeType: string;
}

export const MAX_EVENTS_PER_MINUTE = 30;
const MAX_FRAMES = 50;

/** Reads a DSN (`https://<key>@<host>[/<path>]/<project>`), or undefined when it is not one. */
export function parseDsn(dsn: string | undefined): Dsn | undefined {
  if (!dsn) return undefined;
  try {
    const url = new URL(dsn.trim());
    const parts = url.pathname.replace(/\/+$/, "").split("/");
    const project = parts.pop();
    if (!/^https?:$/.test(url.protocol) || !url.username || !project) return undefined;
    return { endpoint: `${url.protocol}//${url.host}${parts.join("/")}/api/${project}/envelope/`, publicKey: url.username };
  } catch {
    return undefined;
  }
}

const EMAIL = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g;
const IPV4 = /\b(?:\d{1,3}\.){3}\d{1,3}\b/g;
const IPV6_CANDIDATE = /(?<![\w:.])(?:[0-9A-Fa-f]{0,4}:){2,7}(?:\d{1,3}(?:\.\d{1,3}){3}|[0-9A-Fa-f]{0,4})(?![\w:])/g;

/** Replaces email and IP addresses with [email] and [ip]; times such as 12:30:15 stay (as in the backend's Scrubber). */
export function scrub(text: string): string {
  return text
    .replace(EMAIL, "[email]")
    .replace(IPV6_CANDIDATE, (match) =>
      (match.includes("::") ? /[^:]/.test(match) : match.split(":").length === 8) ? "[ip]" : match,
    )
    .replace(IPV4, "[ip]");
}

/** A browser error as the dashboard reports it (src/lib/browser-errors.ts). */
export interface BrowserErrorReport {
  /** What caught it: an uncaught error, an unhandled promise rejection, or an error boundary (RouteError). */
  source: "error" | "unhandledrejection" | "boundary";
  type: string;
  message: string;
  stack?: string;
}

const BROWSER_SOURCES = new Set<BrowserErrorReport["source"]>(["error", "unhandledrejection", "boundary"]);

export { BROWSER_LIMITS };

/** A browser report from a request body, or undefined when it is not one. */
export function parseBrowserReport(body: unknown): BrowserErrorReport | undefined {
  if (typeof body !== "object" || body === null || Array.isArray(body)) return undefined;
  const { source, type, message, stack } = body as Record<string, unknown>;
  if (typeof source !== "string" || !BROWSER_SOURCES.has(source as BrowserErrorReport["source"])) return undefined;
  if (typeof type !== "string" || type.length === 0 || type.length > BROWSER_LIMITS.type) return undefined;
  if (typeof message !== "string" || message.length > BROWSER_LIMITS.message) return undefined;
  if (stack !== undefined && (typeof stack !== "string" || stack.length > BROWSER_LIMITS.stack)) return undefined;
  return { source: source as BrowserErrorReport["source"], type, message, ...(stack ? { stack } : {}) };
}

interface Frame {
  function: string;
  filename: string;
  lineno: number;
  colno: number;
  in_app: boolean;
}

/**
 * The frames of a browser stack, oldest first: V8's `at fn (url:line:col)` and Firefox's and Safari's
 * `fn@url:line:col`. A file is named by its path only, without the origin and the query string; frames of the
 * dashboard's own scripts (/_next/) are in-app.
 */
function browserFrames(stack: string | undefined): Frame[] {
  const parsed: Frame[] = [];
  for (const line of (stack ?? "").split("\n").slice(0, MAX_FRAMES + 1)) {
    const match = /^\s*at (?:(.+?) \()?(.+?):(\d+):(\d+)\)?$/.exec(line) ?? /^\s*(.*?)@(.+?):(\d+):(\d+)$/.exec(line);
    if (!match) continue;
    const filename = pathOf(match[2]);
    parsed.push({
      function: match[1] || "?",
      filename,
      lineno: Number(match[3]),
      colno: Number(match[4]),
      in_app: filename.startsWith("/_next/"),
    });
  }
  return parsed.slice(0, MAX_FRAMES).reverse();
}

/** A script URL's path, without origin, query string or fragment; anything that is not a URL is scrubbed. */
function pathOf(file: string): string {
  try {
    return new URL(file).pathname;
  } catch {
    return scrub(file.split(/[?#]/)[0]);
  }
}

/** The frames of a V8 stack, oldest first as Sentry expects. */
function frames(stack: string | undefined): Frame[] {
  const parsed: Frame[] = [];
  for (const line of (stack ?? "").split("\n").slice(1, MAX_FRAMES + 1)) {
    const match = /^\s*at (?:(.+?) \()?(.+?):(\d+):(\d+)\)?$/.exec(line);
    if (!match) continue;
    const filename = match[2];
    parsed.push({
      function: match[1] ?? "?",
      filename,
      lineno: Number(match[3]),
      colno: Number(match[4]),
      in_app: !filename.includes("node_modules") && !filename.startsWith("node:"),
    });
  }
  return parsed.reverse();
}

/** The error and its causes, the root cause first. */
function exceptions(error: unknown) {
  const chain: unknown[] = [];
  for (let cause: unknown = error; cause !== undefined && cause !== null && !chain.includes(cause) && chain.length < 10; ) {
    chain.push(cause);
    cause = cause instanceof Error ? cause.cause : undefined;
  }
  return chain.reverse().map((cause) =>
    cause instanceof Error
      ? { type: cause.name, value: scrub(cause.message), stacktrace: { frames: frames(cause.stack) } }
      : { type: "Error", value: scrub(String(cause)) },
  );
}

/** The envelope of one server error. */
export function envelope(
  error: unknown,
  request: { method: string },
  context: RequestErrorContext,
  env: Record<string, string | undefined>,
  now: Date = new Date(),
): string {
  const eventId = crypto.randomUUID().replaceAll("-", "");
  const digest = typeof error === "object" && error !== null && "digest" in error ? String(error.digest) : undefined;
  const event = {
    event_id: eventId,
    timestamp: now.toISOString(),
    platform: "node",
    level: "error",
    logger: "next.js",
    environment: env.ERROR_TRACKING_ENVIRONMENT || "development",
    ...(env.ERROR_TRACKING_RELEASE ? { release: env.ERROR_TRACKING_RELEASE } : {}),
    message: { formatted: scrub(error instanceof Error ? error.message : String(error)) },
    exception: { values: exceptions(error) },
    tags: {
      service: "web",
      route_path: context.routePath,
      route_type: context.routeType,
      method: request.method,
      ...(digest ? { digest } : {}),
    },
    sdk: { name: "openmetrics.web", version: "1" },
  };
  const payload = JSON.stringify(event);
  return [
    JSON.stringify({ event_id: eventId, sent_at: now.toISOString() }),
    JSON.stringify({ type: "event", length: new TextEncoder().encode(payload).length }),
    payload,
  ].join("\n") + "\n";
}

/** The envelope of one browser error: its scrubbed message and frames, and what caught it. */
export function browserEnvelope(
  report: BrowserErrorReport,
  env: Record<string, string | undefined>,
  now: Date = new Date(),
): string {
  const eventId = crypto.randomUUID().replaceAll("-", "");
  const message = scrub(report.message);
  const event = {
    event_id: eventId,
    timestamp: now.toISOString(),
    platform: "javascript",
    level: "error",
    logger: "browser",
    environment: env.ERROR_TRACKING_ENVIRONMENT || "development",
    ...(env.ERROR_TRACKING_RELEASE ? { release: env.ERROR_TRACKING_RELEASE } : {}),
    message: { formatted: message },
    exception: { values: [{ type: scrub(report.type), value: message, stacktrace: { frames: browserFrames(report.stack) } }] },
    tags: { service: "web-browser", source: report.source },
    sdk: { name: "openmetrics.web", version: "1" },
  };
  const payload = JSON.stringify(event);
  return [
    JSON.stringify({ event_id: eventId, sent_at: now.toISOString() }),
    JSON.stringify({ type: "event", length: new TextEncoder().encode(payload).length }),
    payload,
  ].join("\n") + "\n";
}

const sent: number[] = [];

/** Sends a server error, if error tracking is configured and the rate limit allows; never throws. */
export async function reportRequestError(
  error: unknown,
  request: { method: string },
  context: RequestErrorContext,
  env: Record<string, string | undefined> = process.env,
  send: typeof fetch = fetch,
): Promise<void> {
  await sendEnvelope(() => envelope(error, request, context, env), env, send);
}

/** Sends a browser error, under the same conditions as {@link reportRequestError}; never throws. */
export async function reportBrowserError(
  report: BrowserErrorReport,
  env: Record<string, string | undefined> = process.env,
  send: typeof fetch = fetch,
): Promise<void> {
  await sendEnvelope(() => browserEnvelope(report, env), env, send);
}

/** Whether error tracking is configured. */
export function errorTrackingEnabled(env: Record<string, string | undefined> = process.env): boolean {
  return parseDsn(env.ERROR_TRACKING_DSN) !== undefined;
}

async function sendEnvelope(
  body: () => string,
  env: Record<string, string | undefined>,
  send: typeof fetch,
): Promise<void> {
  const dsn = parseDsn(env.ERROR_TRACKING_DSN);
  if (!dsn) return;
  const now = Date.now();
  while (sent.length > 0 && sent[0] < now - 60_000) sent.shift();
  if (sent.length >= MAX_EVENTS_PER_MINUTE) return;
  sent.push(now);
  try {
    const response = await send(dsn.endpoint, {
      method: "POST",
      headers: {
        "Content-Type": "application/x-sentry-envelope",
        "X-Sentry-Auth": `Sentry sentry_version=7, sentry_client=openmetrics.web/1, sentry_key=${dsn.publicKey}`,
      },
      body: body(),
      signal: AbortSignal.timeout(3_000),
    });
    if (!response.ok) console.warn(`Error tracking answered ${response.status}; the event was dropped.`);
  } catch (failure) {
    console.warn(`Error tracking could not be reached; the event was dropped: ${String(failure)}`);
  }
}

/** For tests: forgets the rate limit. */
export function resetRateLimit() {
  sent.length = 0;
}
