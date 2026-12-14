"use client"; // Error boundaries must be Client Components.

import { RouteError } from "@/components/common/RouteError";

/**
 * Error boundary for every page. All routes are direct children of the root
 * layout, so this one boundary covers each of them and keeps the sidebar and
 * top bar usable. Errors in the root layout itself are handled by global-error.tsx.
 */
export default function Error({ error, retry }: { error: unknown; retry: () => void }) {
  return <RouteError error={error} retry={retry} />;
}
