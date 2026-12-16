import { uuidv7 } from "./uuid";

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
 * Custom properties of an event. Names are 1–64 characters, `[A-Za-z_][A-Za-z0-9_]*`;
 * objects nest up to 3 levels and are flattened to dotted paths (`cart.coupon`); at most 50
 * properties per event after flattening. Properties whose value is `undefined` are left out.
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

export interface TrackOptions {
  revenue?: Revenue;
}

/** One event of the tracking protocol (contracts/tracking-protocol.schema.json). */
export interface TrackedEvent {
  event_id: string;
  name: string;
  url: string;
  referrer?: string;
  properties?: Properties;
  revenue?: Revenue;
}

export interface TrackerOptions {
  /** The site's public tracking key (`om_pk_…`). */
  key: string;
  /** Origin (or base URL) of the ingest API; events go to `${api}/t/v1/events`. */
  api: string;
  /** The window to track; a parameter so tests can pass their own. */
  win?: Window;
}

export interface Tracker {
  /** Sends a pageview for the current URL unless it was the last one tracked. */
  pageview(): void;
  /**
   * Sends a custom event. Returns false, sends nothing and logs a warning for an obvious
   * mistake: an empty, reserved (`pageview`) or malformed name, properties that are not an
   * object, or a malformed revenue. Everything else is checked by the server.
   */
  track(name: string, properties?: Properties, options?: TrackOptions): boolean;
}

/** Retries after a network error, 429 or 503 (docs/ARCHITECTURE.md section 7.5). */
export const MAX_RETRIES = 3;
/** Wait before the first retry; doubled for each further one (1 s, 2 s, 4 s). */
export const RETRY_BASE_MS = 1000;
/** At most this many events per request (tracking protocol, batch_max_events). */
export const MAX_BATCH = 100;
/** The largest body ingest accepts from a browser (tracking protocol, browser_body_max_bytes). */
export const MAX_BODY_BYTES = 32768;

/**
 * Tracks pageviews on load and on single-page-app navigation and delivers them best-effort:
 * `fetch` with `keepalive` while the page is shown, retried with backoff and the same
 * `event_id`; `sendBeacon` for events still waiting for a retry when the page is hidden or
 * closed. Nothing is stored on the device: no cookies, no localStorage.
 */
export function createTracker({ key, api, win = window }: TrackerOptions): Tracker {
  const doc = win.document;
  const loc = win.location;
  const hist = win.history;
  // Trailing slashes are trimmed with a loop: a regular expression could backtrack (ReDoS).
  while (api.endsWith("/")) api = api.slice(0, -1);
  const endpoint = api + "/t/v1/events?key=" + encodeURIComponent(key);
  // Events waiting for a retry, with their timer. Flushed with sendBeacon on pagehide.
  const waiting = new Map<TrackedEvent, ReturnType<typeof setTimeout>>();
  // The page (path and query) last tracked; the hash is ignored.
  let last: string | undefined;
  let lastUrl = "";

  // A text/plain body (fetch's default for a string) keeps the request "simple", so the
  // browser sends no CORS preflight; the server reads it as JSON (tracking protocol).
  const body = (events: TrackedEvent[]) => JSON.stringify({ events });

  const deliver = (event: TrackedEvent, attempt: number): void => {
    if (doc.visibilityState == "hidden") {
      beacon([event]);
      return;
    }
    win
      .fetch(endpoint, { method: "POST", body: body([event]), keepalive: true, credentials: "omit" })
      .then(
        (res) => res.status == 429 || res.status == 503,
        () => true,
      )
      .then((retry) => {
        if (retry && attempt < MAX_RETRIES) {
          waiting.set(
            event,
            setTimeout(() => {
              waiting.delete(event);
              deliver(event, attempt + 1);
            }, RETRY_BASE_MS << attempt),
          );
        }
      });
  };

  // The response of a beacon is not readable, so it cannot be retried (section 7.5). Events go in requests that
  // ingest accepts: at most MAX_BATCH events and MAX_BODY_BYTES each, so one refused batch cannot lose them all.
  const beacon = (events: TrackedEvent[]) => {
    let batch: TrackedEvent[] = [];
    const send = () => {
      if (batch.length) win.navigator.sendBeacon?.(endpoint, body(batch));
      batch = [];
    };
    for (const event of events) {
      if (batch.length == MAX_BATCH || new Blob([body([...batch, event])]).size > MAX_BODY_BYTES) send();
      batch.push(event);
    }
    send();
  };

  const flush = () => {
    const events = [...waiting.keys()];
    waiting.forEach((timer) => clearTimeout(timer));
    waiting.clear();
    beacon(events);
  };

  const pageview = (onlyNewPath?: boolean) => {
    const page = loc.pathname + loc.search;
    const same = page == last || (onlyNewPath && last?.split("?")[0] == loc.pathname);
    // The first pageview has the document's referrer; later ones the page navigated from.
    const referrer = last == undefined ? doc.referrer : lastUrl;
    // Updated even when nothing is sent, so the next navigation compares with the real URL.
    last = page;
    lastUrl = loc.href;
    if (same) return;
    const event: TrackedEvent = { event_id: uuidv7(), name: "pageview", url: loc.href };
    if (referrer) event.referrer = referrer;
    deliver(event, 0);
  };

  // pushState and popstate are navigations. replaceState counts only when the path changes,
  // because apps also use it to keep filters or scroll state in the query string.
  const wrap = (method: "pushState" | "replaceState", onlyNewPath?: boolean) => {
    const original = hist[method];
    hist[method] = function (this: History, ...args: Parameters<History["pushState"]>) {
      original.apply(this, args);
      pageview(onlyNewPath);
    };
  };
  wrap("pushState");
  wrap("replaceState", true);
  win.addEventListener("popstate", () => pageview());
  win.addEventListener("pagehide", flush);
  doc.addEventListener("visibilitychange", () => {
    if (doc.visibilityState == "hidden") flush();
  });

  const track: Tracker["track"] = (name, properties, options) => {
    const revenue = options?.revenue;
    const mistake =
      name == "pageview"
        ? "the name pageview is reserved"
        : typeof name != "string" || !/^[\w.:-]{1,120}$/.test(name)
          ? "the name needs 1-120 of A-Z a-z 0-9 _ . : -"
          : properties != null && (typeof properties != "object" || Array.isArray(properties))
            ? "properties must be an object"
            : revenue &&
                (!/^[A-Z]{3}$/.test(revenue.currency) ||
                  !(typeof revenue.amount == "string" || Number.isFinite(revenue.amount)))
              ? "revenue needs an amount and an upper-case ISO 4217 currency"
              : "";
    if (mistake) {
      console.warn(`Open Metrics: event "${name}" not sent: ${mistake}.`);
      return false;
    }
    const event: TrackedEvent = { event_id: uuidv7(), name, url: loc.href };
    if (properties) event.properties = properties;
    if (revenue) event.revenue = { amount: revenue.amount, currency: revenue.currency };
    deliver(event, 0);
    return true;
  };

  return { pageview: () => pageview(), track };
}
