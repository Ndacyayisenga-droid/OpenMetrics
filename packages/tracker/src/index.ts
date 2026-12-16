import { createTracker, type Tracker } from "./tracker";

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
// data-key is required; data-api defaults to the origin the script is loaded from.
const script = document.currentScript as HTMLScriptElement | null;
const key = script?.dataset.key;

if (key) {
  const tracker = createTracker({ key, api: script.dataset.api || new URL(script.src).origin });
  tracker.pageview();
  const queued = window.openmetrics?.q;
  window.openmetrics = { track: tracker.track };
  queued?.forEach((args) => tracker.track(...args));
} else {
  console.warn("Open Metrics: the script tag needs a data-key attribute.");
}
