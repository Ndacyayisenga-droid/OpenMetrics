"use client"; // Error boundaries must be Client Components.

import { RouteError } from "@/components/common/RouteError";

/**
 * Error boundary for every page of the (app) group, nested ones included: it sits
 * below the group's layout, so the sidebar and top bar stay usable. Errors in the
 * layouts themselves are handled by global-error.tsx.
 */
export default function Error({ error, retry }: { error: unknown; retry: () => void }) {
  return <RouteError error={error} retry={retry} />;
}
