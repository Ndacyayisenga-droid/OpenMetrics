// Vue integration of the Open Metrics tracker (D8): a plugin that starts the tracker once, in the browser, with the
// site's tracking key. Vue Router (history mode) and other routers navigate through the History API, which the tracker
// follows, so every navigation is a pageview without a router hook. Rendering on the server sends nothing.
//
// The plugin does not import Vue: an object plugin is an install(app, options) function, so the package has no runtime
// dependency and works with every Vue 3 version.

import { init, track, type InitOptions } from "@openmetrics/tracker";

export { initialized, pageview, track } from "@openmetrics/tracker";
export type { InitOptions, Properties, Revenue, TrackOptions } from "@openmetrics/tracker";

/** The plugin's options: the tracker's settings, with the key named `trackingKey` as in the React SDK. */
export interface OpenMetricsOptions extends Omit<InitOptions, "key"> {
  /** The site's public tracking key (`om_pk_…`). */
  trackingKey: string;
}

/**
 * The Vue plugin: `app.use(OpenMetrics, { trackingKey, api })`. It starts the tracker, which sends the first pageview,
 * then one for every navigation. Installing it again, in another app on the same page, does not start a second tracker.
 */
export const OpenMetrics = {
  install(_app: unknown, options: OpenMetricsOptions): void {
    const { trackingKey, ...settings } = options;
    init({ ...settings, key: trackingKey });
  },
};

/** For `<script setup>` and composables: the tracker's `track(name, properties?, options?)`. */
export function useTrack(): typeof track {
  return track;
}
