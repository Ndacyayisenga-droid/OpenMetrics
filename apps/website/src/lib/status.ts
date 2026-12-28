import "server-only";

/** A component of the service and how the status page checks it. */
type Component = {
  id: "ingest" | "api" | "dashboard";
  name: string;
  description: string;
  /** Which origin serves it: the dashboard's, or the one tracked websites and API clients send to. */
  origin: "app" | "api";
  path: string;
  init: RequestInit;
  /** Whether an answer with this status means the component works. */
  up: (status: number) => boolean;
};

/**
 * The checks of tools/uptime.mjs (docs/operations.md, "Uptime"), plus the API. A 502, 503 or 504 comes from the
 * reverse proxy when the service behind it is down; anything below 500 comes from the service itself.
 */
export const COMPONENTS: readonly Component[] = [
  {
    id: "ingest",
    name: "Event collection",
    description: "Receiving pageviews and events from tracked websites.",
    origin: "api",
    path: "/t/v1/events",
    init: { method: "POST", headers: { "Content-Type": "text/plain" }, body: "{}" },
    up: (status) => status < 500,
  },
  {
    id: "api",
    name: "API",
    description: "The Stats API and the other requests with an API key.",
    // An unknown key: the backend answers 401, the reverse proxy 502 to 504 when it is down.
    origin: "api",
    path: "/api/v1/sites/status-check/stats/aggregate",
    init: { method: "GET", headers: { Authorization: "Bearer om_sk_status_check" } },
    up: (status) => status < 500,
  },
  {
    id: "dashboard",
    name: "Dashboard",
    description: "Signing in and viewing reports.",
    origin: "app",
    path: "/login",
    init: { method: "GET" },
    up: (status) => status === 200,
  },
];

export type ComponentState = "operational" | "down" | "unchecked";

export type ComponentStatus = {
  id: Component["id"];
  name: string;
  description: string;
  state: ComponentState;
};

const TIMEOUT_MS = 5_000;

/** The public origins the status page checks; a component whose origin is `null` is not checked. */
export type StatusOrigins = { app: string | null; api: string | null };

/** Checks every component against its origin; never throws. */
export async function checkComponents(
  origins: StatusOrigins,
  send: typeof fetch = fetch,
): Promise<ComponentStatus[]> {
  return Promise.all(
    COMPONENTS.map(async ({ id, name, description, origin, path, init, up }): Promise<ComponentStatus> => {
      const base = origins[origin];
      if (!base) return { id, name, description, state: "unchecked" };
      try {
        const response = await send(`${base}${path}`, {
          ...init,
          redirect: "manual",
          cache: "no-store",
          signal: AbortSignal.timeout(TIMEOUT_MS),
        });
        await response.body?.cancel();
        return { id, name, description, state: up(response.status) ? "operational" : "down" };
      } catch {
        return { id, name, description, state: "down" };
      }
    }),
  );
}

/** The overall state: down if any component is down, unchecked if none was checked. */
export function overall(statuses: readonly ComponentStatus[]): ComponentState {
  if (statuses.some((status) => status.state === "down")) return "down";
  if (statuses.every((status) => status.state === "unchecked")) return "unchecked";
  return "operational";
}
