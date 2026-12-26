// Open Metrics for Node.js servers (docs/ARCHITECTURE.md D8, section 7.6): events are sent in batches with a secret API
// key, and delivered at least once while the process runs. Each event gets its event_id when it is tracked and keeps it
// on every retry, so ingest acknowledges a repeated event without storing it twice (section 7.4). Retries follow the
// tracking protocol: network errors, 5xx and 429, with exponential backoff, jitter and Retry-After; never 4xx otherwise.
// The buffer is bounded: when it is full the oldest event is dropped and reported to onDrop and in metrics().

import { randomFillSync } from "node:crypto";

/** A property value the tracking protocol accepts (docs/ARCHITECTURE.md section 7.2). */
export type Scalar = string | number | boolean | null;
/** Arrays hold up to 50 scalars of one type. */
export type ArrayValue = string[] | number[] | boolean[];
/** The third and deepest level of properties: scalars and arrays only. */
export interface PropertiesLevel3 {
  [name: string]: Scalar | ArrayValue | undefined;
}
/** The second level of properties. */
export interface PropertiesLevel2 {
  [name: string]: Scalar | ArrayValue | PropertiesLevel3 | undefined;
}
/**
 * Custom properties of an event. Names are 1–64 characters, `[A-Za-z_][A-Za-z0-9_]*`; objects nest up to 3 levels and
 * are flattened to dotted paths (`cart.coupon`); at most 50 properties per event after flattening. Properties whose
 * value is `undefined` are left out.
 */
export interface Properties {
  [name: string]: Scalar | ArrayValue | PropertiesLevel2 | undefined;
}

/** Revenue of an event. A negative amount records a refund. */
export interface Revenue {
  /** Decimal with at most 4 decimal places. A string keeps the exact value: `"49.99"`. */
  amount: string | number;
  /** ISO 4217 code in upper case: `"EUR"`. */
  currency: string;
}

/** The end user an event is about, so it gets the same daily visitor as their browser events. Never stored. */
export interface Visitor {
  /** The end user's IP address (IPv4 or IPv6), not the server's. */
  ip?: string;
  /** The end user's User-Agent header. */
  userAgent?: string;
}

/** Settings of one event besides its name and properties. */
export interface TrackOptions {
  /** Absolute http or https URL of the page the event belongs to. Required for pageviews. */
  url?: string;
  /** Absolute URL of the referring page. */
  referrer?: string;
  /** When the event happened; defaults to the time of the call. Ingest accepts 7 days back to 5 minutes ahead. */
  timestamp?: Date | string;
  revenue?: Revenue;
  /** Version of the event's schema in the site's schema registry. */
  schemaVersion?: number;
  visitor?: Visitor;
}

/** One event as it is sent (contracts/tracking-protocol.schema.json). */
export interface TrackedEvent {
  event_id: string;
  name: string;
  timestamp: string;
  url?: string;
  referrer?: string;
  schema_version?: number;
  revenue?: Revenue;
  properties?: Properties;
  context?: { ip?: string; user_agent?: string };
}

/**
 * Why events were not delivered:
 * - `buffer_full`: the buffer held `maxBufferSize` events, so the oldest was dropped for a new one;
 * - `rejected`: ingest refused the event or the request (4xx other than 429), so sending it again cannot help;
 * - `delivery_failed`: it could not be delivered after `maxRetries` retries, or ingest asked to wait longer than
 *   `maxRetryDelay`;
 * - `shutdown`: `shutdown()` ran out of time before the event was delivered;
 * - `closed`: it was tracked after `shutdown()` was called.
 */
export type DropReason = "buffer_full" | "rejected" | "delivery_failed" | "shutdown" | "closed";

/** An event that was not delivered. */
export interface DroppedEvent {
  event: TrackedEvent;
  /** The reason code from ingest (reason-codes.md), for `rejected` and `delivery_failed` when ingest answered. */
  code?: string;
  /** HTTP status of ingest's answer, when there was one. */
  status?: number;
}

/** Counters since the client was created, for logs and metrics. */
export interface Metrics {
  /** Events waiting to be sent, without the batch being sent. */
  buffered: number;
  /** Events ingest accepted (including repeats of events it had accepted already). */
  accepted: number;
  /** Accepted events that ingest changed or flagged, for example a truncated value. */
  warned: number;
  /** Requests sent again after a network error, 5xx or 429. */
  retries: number;
  /** Events not delivered, by reason. */
  dropped: Record<DropReason, number>;
}

export interface OpenMetricsOptions {
  /** A secret API key with the scope `events:write` (`om_sk_…`). Keep it on the server. */
  apiKey: string;
  /** The site's tracking key (`om_pk_…`); it chooses the site and the environment. */
  trackingKey: string;
  /** Base URL of the ingest API; events go to `${api}/t/v1/events`. */
  api: string;
  /** Events per request, 1–100 (default 100). */
  batchSize?: number;
  /** Milliseconds between sends of what is buffered (default 5000). 0 sends only when a batch is full or on flush(). */
  flushInterval?: number;
  /** Events held at most; when full the oldest is dropped (default 1000). */
  maxBufferSize?: number;
  /** Retries of a request after its first attempt (default 5). */
  maxRetries?: number;
  /** Milliseconds before the first retry; it doubles with every retry, with jitter (default 500). */
  minRetryDelay?: number;
  /** Longest wait before a retry in milliseconds, also for Retry-After (default 30000). */
  maxRetryDelay?: number;
  /** Milliseconds a request may take before it counts as a network error (default 10000). */
  timeout?: number;
  /** Send what is buffered when Node's event loop empties (`beforeExit`; default true). Signals need shutdown(). */
  flushOnExit?: boolean;
  /** Called with events that were not delivered and why. */
  onDrop?: (events: DroppedEvent[], reason: DropReason) => void;
  /** The fetch implementation (default the global fetch of Node 18 and later). */
  fetch?: typeof fetch;
}

/** The largest body ingest accepts from a server (x-limits server_body_max_bytes). */
export const MAX_BODY_BYTES = 524_288;
/** The most events ingest accepts in one request (x-limits batch_max_events). */
export const MAX_BATCH_SIZE = 100;

interface Queued {
  event: TrackedEvent;
  json: string;
}

interface Problem {
  code?: string;
  accepted?: number;
  rejected?: { index: number; code: string }[];
  warnings?: unknown[];
}

/** Sends events from a Node.js server to Open Metrics. Create one per process and call `shutdown()` before it exits. */
export class OpenMetrics {
  readonly #endpoint: string;
  readonly #headers: Record<string, string>;
  readonly #batchSize: number;
  readonly #maxBufferSize: number;
  readonly #maxRetries: number;
  readonly #minRetryDelay: number;
  readonly #maxRetryDelay: number;
  readonly #timeout: number;
  readonly #onDrop: OpenMetricsOptions["onDrop"];
  readonly #fetch: typeof fetch;
  readonly #queue: Queued[] = [];
  readonly #metrics: Omit<Metrics, "buffered" | "dropped"> = { accepted: 0, warned: 0, retries: 0 };
  readonly #dropped: Record<DropReason, number> = {
    buffer_full: 0,
    rejected: 0,
    delivery_failed: 0,
    shutdown: 0,
    closed: 0,
  };
  readonly #timer: ReturnType<typeof setInterval> | undefined;
  readonly #onExit: (() => void) | undefined;
  #sending: Promise<void> | undefined;
  #closing: Promise<void> | undefined;
  #deadline: number | undefined;
  #wake: (() => void) | undefined;

  constructor(options: OpenMetricsOptions) {
    for (const name of ["apiKey", "trackingKey", "api"] as const) {
      if (typeof options[name] != "string" || options[name].trim() == "") {
        throw new TypeError(`Open Metrics: ${name} is required.`);
      }
    }
    let api: URL;
    try {
      api = new URL(options.api);
    } catch {
      throw new TypeError("Open Metrics: api must be an absolute http or https URL.");
    }
    if (api.protocol != "http:" && api.protocol != "https:") {
      throw new TypeError("Open Metrics: api must be an absolute http or https URL.");
    }
    // Trailing slashes are cut without a regular expression, which would backtrack on a long run of them.
    let end = options.api.length;
    while (end > 0 && options.api[end - 1] == "/") end--;
    this.#endpoint = options.api.slice(0, end) + "/t/v1/events";
    this.#headers = {
      authorization: `Bearer ${options.apiKey}`,
      "x-om-key": options.trackingKey,
      "content-type": "application/json",
    };
    this.#batchSize = whole("batchSize", options.batchSize ?? MAX_BATCH_SIZE, 1, MAX_BATCH_SIZE);
    this.#maxBufferSize = whole("maxBufferSize", options.maxBufferSize ?? 1000, 1);
    this.#maxRetries = whole("maxRetries", options.maxRetries ?? 5, 0);
    this.#minRetryDelay = whole("minRetryDelay", options.minRetryDelay ?? 500, 0);
    this.#maxRetryDelay = whole("maxRetryDelay", options.maxRetryDelay ?? 30_000, this.#minRetryDelay);
    this.#timeout = whole("timeout", options.timeout ?? 10_000, 1);
    this.#onDrop = options.onDrop;
    const fetcher = options.fetch ?? globalThis.fetch;
    if (typeof fetcher != "function") throw new TypeError("Open Metrics: no fetch; use Node.js 18 or later.");
    this.#fetch = fetcher;
    const interval = whole("flushInterval", options.flushInterval ?? 5000, 0);
    if (interval > 0) {
      this.#timer = setInterval(() => {
        if (this.#queue.length > 0) void this.flush();
      }, interval);
      // The timer alone does not keep the process alive; beforeExit sends what is left.
      this.#timer.unref?.();
    }
    if (options.flushOnExit ?? true) {
      this.#onExit = () => {
        if (this.#queue.length > 0) void this.flush();
      };
      process.on("beforeExit", this.#onExit);
    }
  }

  /**
   * Buffers a custom event and returns its event_id. It is sent with the next batch: when `batchSize` events are
   * buffered, every `flushInterval`, on `flush()` and on `shutdown()`.
   */
  track(name: string, properties?: Properties, options: TrackOptions = {}): string {
    const event: TrackedEvent = { event_id: uuidv7(), name, timestamp: time(options.timestamp) };
    if (options.url !== undefined) event.url = options.url;
    if (options.referrer !== undefined) event.referrer = options.referrer;
    if (options.schemaVersion !== undefined) event.schema_version = options.schemaVersion;
    if (options.revenue !== undefined) event.revenue = options.revenue;
    if (properties !== undefined) event.properties = properties;
    const visitor = options.visitor;
    if (visitor && (visitor.ip !== undefined || visitor.userAgent !== undefined)) {
      event.context = {};
      if (visitor.ip !== undefined) event.context.ip = visitor.ip;
      if (visitor.userAgent !== undefined) event.context.user_agent = visitor.userAgent;
    }
    // Serialized now, so changing the objects passed in afterwards does not change what is sent.
    const json = JSON.stringify(event);
    const queued: Queued = { event: JSON.parse(json) as TrackedEvent, json };
    if (this.#closing) {
      this.#drop([{ event: queued.event }], "closed");
      return event.event_id;
    }
    if (this.#queue.length >= this.#maxBufferSize) {
      this.#drop([{ event: this.#queue.shift()!.event }], "buffer_full");
    }
    this.#queue.push(queued);
    if (this.#queue.length >= this.#batchSize) void this.flush();
    return event.event_id;
  }

  /** Buffers a pageview of `url`, for pages rendered on the server; returns its event_id. */
  pageview(url: string, options: Omit<TrackOptions, "url"> = {}, properties?: Properties): string {
    return this.track("pageview", properties, { ...options, url });
  }

  /**
   * Sends everything buffered, including events tracked while it runs, and resolves when the buffer is empty. It never
   * rejects: events that cannot be delivered go to `onDrop`.
   */
  flush(): Promise<void> {
    this.#sending ??= this.#drain().finally(() => {
      this.#sending = undefined;
    });
    return this.#sending;
  }

  /**
   * Stops the timer, sends what is buffered and resolves once it is delivered or `timeout` milliseconds have passed
   * (default 10000); events still undelivered then are dropped as `shutdown`. Events tracked afterwards are dropped as
   * `closed`. Call it when the process is asked to stop, for example on SIGTERM.
   */
  shutdown(timeout = 10_000): Promise<void> {
    if (this.#closing) return this.#closing;
    if (this.#timer) clearInterval(this.#timer);
    if (this.#onExit) process.off("beforeExit", this.#onExit);
    this.#deadline = Date.now() + Math.max(0, timeout);
    // A retry already waiting re-checks its time against the deadline.
    this.#wake?.();
    this.#closing = this.flush();
    return this.#closing;
  }

  /** Counters since the client was created. */
  metrics(): Metrics {
    return { buffered: this.#queue.length, ...this.#metrics, dropped: { ...this.#dropped } };
  }

  async #drain(): Promise<void> {
    while (this.#queue.length > 0) {
      const batch = this.#nextBatch();
      try {
        await this.#deliver(batch);
      } catch {
        // #deliver handles every answer and error itself; this only guards the loop.
        this.#drop(batch.map(({ event }) => ({ event })), "delivery_failed");
      }
    }
  }

  /** Takes up to batchSize events from the buffer, fewer if the body would pass MAX_BODY_BYTES. */
  #nextBatch(): Queued[] {
    const batch: Queued[] = [];
    let bytes = '{"events":[]}'.length;
    while (batch.length < this.#batchSize && this.#queue.length > 0) {
      const size = Buffer.byteLength(this.#queue[0]!.json) + 1;
      if (batch.length > 0 && bytes + size > MAX_BODY_BYTES) break;
      batch.push(this.#queue.shift()!);
      bytes += size;
    }
    return batch;
  }

  async #deliver(batch: Queued[]): Promise<void> {
    const body = `{"events":[${batch.map(({ json }) => json).join(",")}]}`;
    for (let attempt = 0; ; attempt++) {
      if (this.#deadline !== undefined && Date.now() >= this.#deadline) {
        this.#drop(batch.map(({ event }) => ({ event })), "shutdown");
        return;
      }
      let response: Response | undefined;
      try {
        const limit = Math.min(this.#timeout, this.#deadline === undefined ? Infinity : this.#deadline - Date.now());
        response = await this.#fetch(this.#endpoint, {
          method: "POST",
          headers: this.#headers,
          body,
          signal: AbortSignal.timeout(Math.max(1, limit)),
        });
      } catch {
        // A network error or timeout: ingest may have stored the events, so a retry with the same event_ids is safe.
        response = undefined;
      }
      const status = response?.status;
      if (response && status! >= 200 && status! < 300) {
        const answer = await problem(response);
        const rejected = answer.rejected ?? [];
        this.#metrics.accepted += answer.accepted ?? batch.length - rejected.length;
        this.#metrics.warned += answer.warnings?.length ?? 0;
        this.#reject(batch, rejected, status!);
        return;
      }
      if (response && status! < 500 && status != 429) {
        const answer = await problem(response);
        if (status == 413 && batch.length > 1) {
          // One body too large: sent again as two smaller requests, which is not a retry of the same request.
          const half = Math.ceil(batch.length / 2);
          await this.#deliver(batch.slice(0, half));
          await this.#deliver(batch.slice(half));
          return;
        }
        if (answer.rejected && answer.rejected.length > 0) {
          this.#reject(batch, answer.rejected, status!);
        } else {
          this.#drop(
            batch.map(({ event }) => ({ event, status, ...(answer.code ? { code: answer.code } : {}) })),
            "rejected",
          );
        }
        return;
      }
      // A network error, 5xx or 429: retried with the same body, so with the same event_ids.
      const answer = response ? await problem(response) : {};
      const failed = (reason: DropReason) =>
        this.#drop(
          batch.map(({ event }) => ({
            event,
            ...(status === undefined ? {} : { status }),
            ...(answer.code ? { code: answer.code } : {}),
          })),
          reason,
        );
      if (attempt >= this.#maxRetries) {
        failed("delivery_failed");
        return;
      }
      const wait = retryAfter(response?.headers.get("retry-after") ?? null);
      if (wait !== undefined && wait > this.#maxRetryDelay) {
        failed("delivery_failed");
        return;
      }
      const until = Date.now() + Math.max(wait ?? 0, this.#backoff(attempt));
      while (Date.now() < until) {
        if (this.#deadline !== undefined && until > this.#deadline) {
          failed("shutdown");
          return;
        }
        await this.#sleep(until - Date.now());
      }
      this.#metrics.retries++;
    }
  }

  /** Exponential backoff with jitter: between half and all of minRetryDelay × 2^attempt, at most maxRetryDelay. */
  #backoff(attempt: number): number {
    const delay = Math.min(this.#maxRetryDelay, this.#minRetryDelay * 2 ** attempt);
    return delay / 2 + Math.random() * (delay / 2);
  }

  /** Waits, or less if shutdown() wakes it. The timer keeps the process alive, so a retry is not lost on exit. */
  #sleep(ms: number): Promise<void> {
    return new Promise((resolve) => {
      const done = () => {
        clearTimeout(timer);
        this.#wake = undefined;
        resolve();
      };
      const timer = setTimeout(done, ms);
      this.#wake = done;
    });
  }

  /** Drops the events of a batch that ingest rejected one by one. */
  #reject(batch: Queued[], rejected: { index: number; code: string }[], status: number): void {
    const events = rejected
      .filter(({ index }) => batch[index] !== undefined)
      .map(({ index, code }) => ({ event: batch[index]!.event, code, status }));
    if (events.length > 0) this.#drop(events, "rejected");
  }

  #drop(events: DroppedEvent[], reason: DropReason): void {
    this.#dropped[reason] += events.length;
    try {
      this.#onDrop?.(events, reason);
    } catch {
      // A failing callback must not stop delivery of the other events.
    }
  }
}

/** Reads a tracking response body (problem-details.schema.json); an unreadable body reads as empty. */
async function problem(response: Response): Promise<Problem> {
  try {
    const text = await response.text();
    if (text == "") return {};
    const json: unknown = JSON.parse(text);
    return typeof json == "object" && json !== null ? (json as Problem) : {};
  } catch {
    return {};
  }
}

/** Retry-After in milliseconds: delay-seconds or an HTTP date (RFC 9110 section 10.2.3). */
export function retryAfter(value: string | null, now = Date.now()): number | undefined {
  if (value === null) return undefined;
  const text = value.trim();
  if (/^\d+$/.test(text)) return Number(text) * 1000;
  // An HTTP date names its day and month; without letters, Date.parse would read "-5" as the year -5.
  const date = /[A-Za-z]/.test(text) ? Date.parse(text) : NaN;
  return Number.isNaN(date) ? undefined : Math.max(0, date - now);
}

function time(value: Date | string | undefined): string {
  if (value === undefined) return new Date().toISOString();
  return typeof value == "string" ? value : value.toISOString();
}

function whole(name: string, value: number, min: number, max = Number.MAX_SAFE_INTEGER): number {
  if (!Number.isInteger(value) || value < min || value > max) {
    throw new RangeError(`Open Metrics: ${name} must be a whole number from ${min}${max < Number.MAX_SAFE_INTEGER ? ` to ${max}` : ""}.`);
  }
  return value;
}

/**
 * A UUIDv7 (RFC 9562): 48 bits of Unix time in milliseconds, then random bits, with the version and variant set.
 * Generated once per event and reused on every retry (docs/ARCHITECTURE.md section 7.4).
 */
export function uuidv7(now: number = Date.now()): string {
  const b = randomFillSync(new Uint8Array(16));
  for (let i = 5; i >= 0; i--) {
    b[i] = now % 256;
    now = Math.floor(now / 256);
  }
  b[6] = (b[6]! & 15) | 112;
  b[8] = (b[8]! & 63) | 128;
  let s = "";
  for (let i = 0; i < 16; i++) {
    s += (b[i]! + 256).toString(16).slice(1) + (i == 3 || i == 5 || i == 7 || i == 9 ? "-" : "");
  }
  return s;
}
