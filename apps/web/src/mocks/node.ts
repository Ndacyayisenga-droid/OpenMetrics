import { setupServer } from "msw/node";
import { handlers } from "@/mocks/handlers";

/** The mock API for Node: the Next.js server (src/instrumentation.ts) and the tests (vitest.setup.ts). */
export const server = setupServer(...handlers);

/** Report API requests no handler covers; let everything else (fonts, telemetry) through silently. */
export function onUnhandledFrame({ frame, defaults }: { frame: unknown; defaults: { error: () => void } }) {
  const request = (frame as { request?: Request }).request;
  if (request && new URL(request.url).pathname.startsWith("/api/")) defaults.error();
}
