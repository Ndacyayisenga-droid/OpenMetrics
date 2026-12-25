"use client";

// React bindings of the Open Metrics tracker (D8): a provider that starts it once per page, and a hook for custom
// events. Single-page-app navigation through the History API (React Router, TanStack Router and others) is tracked
// by the tracker itself. Rendering on the server sends nothing.

import { init, track, type InitOptions } from "@openmetrics/tracker";
import { useEffect, type ReactNode } from "react";

export { initialized, pageview, track } from "@openmetrics/tracker";
export type { InitOptions, Properties, Revenue, TrackOptions } from "@openmetrics/tracker";

/**
 * The settings of the tracker as props: `trackingKey` is the tracker's `key`, a name React keeps for itself.
 */
export interface OpenMetricsProps extends Omit<InitOptions, "key"> {
  /** The site's public tracking key (`om_pk_…`). */
  trackingKey: string;
}

/** The settings of the tracker, and the app. */
export interface OpenMetricsProviderProps extends OpenMetricsProps {
  children?: ReactNode;
}

/**
 * Starts the tracker when it first mounts: a pageview for the current page, then one per navigation. Put it once near
 * the root of the app. Its settings are read once; later changes have no effect.
 */
export function OpenMetricsProvider({ children, trackingKey, ...options }: OpenMetricsProviderProps) {
  useOpenMetrics({ ...options, key: trackingKey });
  return <>{children}</>;
}

/** Starts the tracker when the calling component first mounts, for apps that do not want a provider. */
export function useOpenMetrics(options: InitOptions): void {
  useEffect(() => {
    // The tracker starts once per page (init ignores later calls), so later renders' options are not needed.
    init(options);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
}

/**
 * Returns the function that sends custom events. Calls made before the provider has mounted (child effects run
 * first) are queued and sent after the first pageview.
 */
export function useTrack(): typeof track {
  return track;
}
