"use client";

// Next.js integration of the Open Metrics tracker (D8): one component in the root layout (App Router) or in _app
// (Pages Router). It starts the tracker once, and sends a pageview when the route changes, also for navigations the
// tracker does not see through the History API. A pageview for the same page is sent once (the tracker compares the
// path and query), so both ways never count a page twice. Rendering on the server sends nothing.

// Only through @openmetrics/react, so the tracker that pageview() reaches is the one useOpenMetrics() started.
import { pageview, useOpenMetrics, type OpenMetricsProps } from "@openmetrics/react";
import { usePathname, useSearchParams } from "next/navigation.js";
import { Suspense, useEffect } from "react";

export { initialized, track, useTrack } from "@openmetrics/react";
export type { OpenMetricsProps, Properties, Revenue, TrackOptions } from "@openmetrics/react";

/**
 * Starts tracking. Put it once in the root layout's body (App Router) or in `pages/_app` (Pages Router). Renders
 * nothing; its settings are read once.
 */
export function OpenMetrics({ trackingKey, ...options }: OpenMetricsProps) {
  useOpenMetrics({ ...options, key: trackingKey });
  // useSearchParams needs a Suspense boundary, or a statically rendered page would render on the client only.
  return (
    <Suspense fallback={null}>
      <RouteChanges />
    </Suspense>
  );
}

/** Sends a pageview when the route's path or query changes; the first one comes from the tracker's start. */
function RouteChanges() {
  const pathname = usePathname();
  const search = useSearchParams()?.toString();
  useEffect(() => {
    pageview();
  }, [pathname, search]);
  return null;
}
