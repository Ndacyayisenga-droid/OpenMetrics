import type { Debug } from "./debug.js";
import { uuidv7 } from "./uuid.js";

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
  /** Sends `outbound_link` for clicks on links to other hosts (`data-outbound`). Off by default. */
  outbound?: boolean;
  /** Sends `file_download` for clicks on links to files with these extensions (`data-downloads`). Off by default. */
  downloads?: readonly string[];
  /** Sends `404` after the first pageview when the browser reports the page's status as 404 (`data-404`). */
  notFound?: boolean;
  /** Sends `scroll_depth` when leaving a page the visitor scrolled at least a quarter of (`data-scroll`). */
  scroll?: boolean;
  /**
   * Sends nothing from a browser with Do-Not-Track or Global Privacy Control on (`data-dnt`), for a site that honours
   * them (the site's privacy setting `respect_dnt`, which also makes ingest drop requests with those headers).
   */
  dnt?: boolean;
}

/** The file extensions `data-downloads` tracks when it has no value. */
export const DOWNLOADS = "pdf,zip,gz,7z,rar,dmg,exe,msi,pkg,deb,apk,csv,xlsx,docx,pptx,txt,epub,mp3,mp4,mov".split(",");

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

/**
 * The local storage key that stops the tracker in a browser while it holds a value, set with
 * `localStorage.setItem("openmetrics_ignore", "1")`: by the site owner in the browser console to leave out their own
 * visits, or by the site for a visitor who opts out. The tracker only reads it and stores nothing itself.
 */
export const IGNORE = "openmetrics_ignore";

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
 * closed. Nothing is stored on the device: no cookies, no localStorage. It only reads the {@link IGNORE} flag,
 * which stops it in a browser where the owner or the site set it on request.
 */
export function createTracker(
  { key, api, win = window, outbound, downloads, notFound, scroll, dnt }: TrackerOptions,
  /** Reports sends, answers and retries; only the debug build passes it (`DEBUG`). */
  debug?: Debug,
): Tracker {
  const doc = win.document;
  const loc = win.location;
  const hist = win.history;
  const nav = win.navigator as Navigator & { globalPrivacyControl?: boolean };
  // Trailing slashes are trimmed with a loop: a regular expression could backtrack (ReDoS).
  while (api.endsWith("/")) api = api.slice(0, -1);
  const endpoint = api + "/t/v1/events?key=" + encodeURIComponent(key);
  // Events waiting for a retry, with their timer. Flushed with sendBeacon on pagehide.
  const waiting = new Map<TrackedEvent, ReturnType<typeof setTimeout>>();
  // The page (path and query) last tracked; the hash is ignored.
  let last: string | undefined;
  let lastUrl = "";
  // Scroll depth of the current page: the deepest quarter reached since the visitor scrolled, and the one sent.
  let depth = 0;
  let sentDepth = 0;

  // A text/plain body (fetch's default for a string) keeps the request "simple", so the
  // browser sends no CORS preflight; the server reads it as JSON (tracking protocol).
  const body = (events: TrackedEvent[]) => JSON.stringify({ events });

  const deliver = (event: TrackedEvent, attempt: number): void => {
    // An excluded or opted-out browser sends nothing (IGNORE), nor one with Do-Not-Track or Global Privacy Control
    // on when the site honours them. Checked on every send, so a change applies at once. Local storage can throw
    // (blocked storage, sandboxed frames); then the flag cannot be set either.
    try {
      if ((dnt && (nav.doNotTrack == "1" || nav.globalPrivacyControl)) || win.localStorage[IGNORE]) {
        if (DEBUG && debug) debug.ignored(event, !!(dnt && (nav.doNotTrack == "1" || nav.globalPrivacyControl)));
        return;
      }
    } catch {}
    if (doc.visibilityState == "hidden") {
      beacon([event]);
      return;
    }
    if (DEBUG && debug) debug.sending([event], attempt);
    win
      .fetch(endpoint, { method: "POST", body: body([event]), keepalive: true, credentials: "omit" })
      .then(
        (res) => {
          if (DEBUG && debug) debug.answered(event, res);
          return res.status == 429 || res.status == 503;
        },
        // A conditional, not a statement in the function, so the regular build keeps its parameterless form.
        DEBUG
          ? (error) => {
              if (debug) debug.failed(event, error);
              return true;
            }
          : () => true,
      )
      .then((retry) => {
        if (retry && attempt < MAX_RETRIES) {
          if (DEBUG && debug) debug.retrying(event, RETRY_BASE_MS << attempt);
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
      if (batch.length) {
        if (DEBUG && debug) debug.sending(batch, null);
        nav.sendBeacon(endpoint, body(batch));
      }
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

  // Sends an event for the page at `url`, with its properties unless there are none, and the `referrer` or `revenue`
  // in `extra` (falsy for none). One builder for all events keeps the script within its size budget.
  const send = (name: string, url: string, properties?: Properties | null, extra?: Partial<TrackedEvent> | false | "") => {
    const event: TrackedEvent = Object.assign({ event_id: uuidv7(), name, url }, extra);
    if (properties) event.properties = properties;
    deliver(event, 0);
  };

  // Scroll depth is sent once per page and depth, when the page is left: hidden, closed or navigated away from.
  const sendDepth = () => {
    if (depth > sentDepth) send("scroll_depth", lastUrl, { depth: (sentDepth = depth) });
  };

  const pageview = (onlyNewPath?: boolean) => {
    const page = loc.pathname + loc.search;
    // (last || "") rather than last?.: the es2017 build spells out optional chaining at length (size budget).
    const same = page == last || (onlyNewPath && (last || "").split("?")[0] == loc.pathname);
    // The first pageview has the document's referrer; later ones the page navigated from.
    const referrer = last == undefined ? doc.referrer : lastUrl;
    // Updated even when nothing is sent, so the next navigation compares with the real URL.
    last = page;
    if (same) {
      lastUrl = loc.href;
      return;
    }
    sendDepth();
    depth = sentDepth = 0;
    lastUrl = loc.href;
    send("pageview", loc.href, null, referrer && { referrer });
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
  win.addEventListener("pagehide", () => {
    if (scroll) sendDepth();
    flush();
  });
  doc.addEventListener("visibilitychange", () => {
    if (doc.visibilityState == "hidden") {
      if (scroll) sendDepth();
      flush();
    }
  });

  if (scroll) {
    win.addEventListener(
      "scroll",
      () => {
        const height = doc.documentElement.scrollHeight;
        const reached = height ? Math.floor(((win.scrollY + win.innerHeight) / height) * 4) * 25 : 0;
        depth = Math.max(depth, Math.min(reached, 100));
      },
      { passive: true },
    );
  }

  // A click on a link, with any button that opens it: the event goes out with keepalive, so it survives the
  // navigation. Only the link's origin and path are sent, without its query or hash.
  const click = (e: Event) => {
    const target = e.target as Element;
    const link = target.closest && (target.closest("a[href]") as HTMLAnchorElement | null);
    if (!link || !/^https?:$/.test(link.protocol)) return;
    const url = link.origin + link.pathname;
    const extension = (/\.(\w+)$/.exec(link.pathname) || [])[1];
    if (downloads && extension && downloads.includes(extension.toLowerCase())) send("file_download", loc.href, { url });
    else if (outbound && link.host != loc.host) send("outbound_link", loc.href, { url });
  };
  if (outbound || downloads) {
    doc.addEventListener("click", click, true);
    doc.addEventListener("auxclick", click, true);
  }

  const track: Tracker["track"] = (name, properties, options) => {
    const revenue = options && options.revenue;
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
    send(name, loc.href, properties, revenue && { revenue: { amount: revenue.amount, currency: revenue.currency } });
    return true;
  };

  return {
    pageview: () => {
      const first = last == undefined;
      pageview();
      // responseStatus: Chromium and Firefox report the page's HTTP status; Safari does not.
      const navigation = notFound && first && (win.performance.getEntriesByType("navigation")[0] as { responseStatus?: number });
      if (navigation && navigation.responseStatus == 404) send("404", loc.href, { path: loc.pathname });
    },
    track,
  };
}
