import { consoleDebug } from "./debug.js";
import { createTracker, DOWNLOADS, type Tracker } from "./tracker.js";

/** What the page sees as `window.openmetrics`. */
export interface OpenMetrics {
  track: Tracker["track"];
}

/** A stub a page can define before the deferred script loads; its calls are replayed. */
interface Stub {
  q?: Parameters<Tracker["track"]>[];
}

declare global {
  interface Window {
    openmetrics?: OpenMetrics & Stub;
  }
}

// Entry of the browser script. Reads its configuration from its own script tag:
//   <script defer src="https://…/om.js" data-key="om_pk_…" data-api="https://…"></script>
// data-key is required; data-api defaults to the origin the script is loaded from. The opt-ins are off unless their
// attribute is present: data-outbound, data-downloads (optionally a list of extensions: "pdf,zip"), data-404 and
// data-scroll (README.md).
const script = document.currentScript as HTMLScriptElement | null;
// && rather than ?.: the es2017 build spells out optional chaining at length (size budget).
const data = script && script.dataset;
const key = data && data.key;

if (key) {
  const downloads = data.downloads;
  // The debug build (om.debug.<hash>.js) reports on the console; in the regular build this is createTracker itself.
  const create: typeof createTracker = DEBUG
    ? (options) => {
        console.log(`Open Metrics: debug build, key ${options.key}, events go to ${options.api}/t/v1/events`);
        return createTracker(options, consoleDebug());
      }
    : createTracker;
  const tracker = create({
    key,
    api: data.api || new URL(script!.src).origin,
    outbound: data.outbound != null,
    downloads: downloads == null ? downloads : downloads ? downloads.toLowerCase().split(/[\s,]+/) : DOWNLOADS,
    notFound: data["404"] != null,
    scroll: data.scroll != null,
    dnt: data.dnt != null,
  });
  tracker.pageview();
  const stub = window.openmetrics;
  const queued = stub && stub.q;
  window.openmetrics = { track: tracker.track };
  if (queued) queued.forEach((args) => tracker.track(...args));
} else {
  console.warn("Open Metrics: the script tag needs a data-key attribute.");
}
