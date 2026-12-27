// Entry of the npm package (dist/lib, D8): the tracker for websites that bundle their JavaScript, and the base of
// @openmetrics/react and @openmetrics/next. One tracker per page, created by init(); calls before it are queued.
// Safe to import during server rendering: nothing runs without a window.

import { consoleDebug } from "./debug.js";
import { createTracker, DOWNLOADS, type Properties, type Tracker, type TrackOptions } from "./tracker.js";

export type { ArrayValue, Properties, PropertiesLevel2, PropertiesLevel3, Revenue, Scalar, TrackOptions } from "./tracker.js";

/** The settings of {@link init}: the script tag's `data-` attributes. */
export interface InitOptions {
  /** The site's public tracking key (`om_pk_…`). */
  key: string;
  /** Where events go: the origin (or base URL) of the ingest API; events are sent to `<api>/t/v1/events`. */
  api: string;
  /** Sends `outbound_link` for clicks on links to other hosts. */
  outbound?: boolean;
  /** Sends `file_download` for clicks on links to files: `true` for the default extensions, or a list. */
  downloads?: boolean | readonly string[];
  /** Sends `404` when the browser reports the page's status as 404. */
  notFound?: boolean;
  /** Sends `scroll_depth` when the visitor leaves a page they scrolled. */
  scroll?: boolean;
  /** Sends nothing from a browser with Do-Not-Track or Global Privacy Control on, for a site that honours them. */
  dnt?: boolean;
  /** Prints every send, ingest's answer with its reason codes, and retries to the console, like the debug build. */
  debug?: boolean;
}

/** Calls of {@link track} before {@link init}, sent after the first pageview; at most this many. */
export const MAX_QUEUED = 100;

let tracker: Tracker | undefined;
let queued: Parameters<Tracker["track"]>[] = [];

const inBrowser = () => typeof window != "undefined" && typeof document != "undefined";

/**
 * Starts tracking: sends a pageview for the current page, then on every single-page-app navigation, and the calls of
 * {@link track} made before. Only the first call on a page counts; later ones return false and change nothing. On the
 * server it does nothing and returns false.
 *
 * @returns whether this call started the tracker
 */
export function init(options: InitOptions): boolean {
  if (tracker || !inBrowser()) return false;
  const { key, api, outbound, downloads, notFound, scroll, dnt, debug } = options;
  if (!key || !api) {
    console.warn("Open Metrics: init needs a key and an api.");
    return false;
  }
  // The script tag's tracker, not its stub: a stub has a queue.
  const script = (window as { openmetrics?: { q?: unknown } }).openmetrics;
  if (script && !script.q) {
    console.warn("Open Metrics: the tracking script is on this page too; use one of them, or visits are counted twice.");
  }
  tracker = createTracker(
    { key, api, outbound, downloads: downloads === true ? DOWNLOADS : downloads || undefined, notFound, scroll, dnt },
    debug ? consoleDebug() : undefined,
  );
  if (debug) console.log(`Open Metrics: debug mode, key ${key}, events go to ${api}`);
  tracker.pageview();
  const calls = queued;
  queued = [];
  for (const call of calls) tracker.track(...call);
  return true;
}

/**
 * Sends a custom event with the current page's URL (see the tracker's README for the rules). Before {@link init} the
 * call is queued (up to {@link MAX_QUEUED}) and checked when it is sent. On the server it does nothing.
 *
 * @returns false if nothing will be sent: an obvious mistake in the event (with a warning), a full queue, or no window
 */
export function track(name: string, properties?: Properties, options?: TrackOptions): boolean {
  if (tracker) return tracker.track(name, properties, options);
  if (!inBrowser() || queued.length >= MAX_QUEUED) return false;
  queued.push([name, properties, options]);
  return true;
}

/**
 * Sends a pageview for the current URL unless it is the page tracked last. Navigations through the History API are
 * tracked without it; call it for a router that changes the URL some other way.
 */
export function pageview(): void {
  tracker?.pageview();
}

/** Whether {@link init} has started the tracker on this page. */
export function initialized(): boolean {
  return tracker != undefined;
}
