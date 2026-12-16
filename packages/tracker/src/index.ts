import { createTracker } from "./tracker";

// Entry of the browser script. Reads its configuration from its own script tag:
//   <script defer src="https://…/om.js" data-key="om_pk_…" data-api="https://…"></script>
// data-key is required; data-api defaults to the origin the script is loaded from.
const script = document.currentScript as HTMLScriptElement | null;
const key = script?.dataset.key;

if (key) {
  createTracker({ key, api: script.dataset.api || new URL(script.src).origin }).pageview();
} else {
  console.warn("Open Metrics: the script tag needs a data-key attribute.");
}
