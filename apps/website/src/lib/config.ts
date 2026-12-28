import "server-only";

/**
 * Where the website points, read at request time so that one image serves every environment:
 * - `APP_URL`: the dashboard, for signing up and in (default `https://app.open-metrics.com`);
 * - `DOCS_URL`: the documentation site (default `https://docs.open-metrics.com`);
 * - `BACKEND_URL`: the backend on the private network, for the plans (unset: pricing shows no plans);
 * - `STATUS_ORIGIN`: the dashboard's public origin, which the status page checks (unset: every component is "not
 *   checked");
 * - `STATUS_API_ORIGIN`: the public origin of event collection and the API, where it is not the dashboard's (unset:
 *   `STATUS_ORIGIN`).
 */
export type SiteConfig = {
  appUrl: string;
  docsUrl: string;
  backendUrl: string | null;
  statusOrigin: string | null;
  statusApiOrigin: string | null;
};

function origin(value: string | undefined): string | null {
  const trimmed = value?.trim().replace(/\/+$/, "");
  if (!trimmed) return null;
  try {
    const url = new URL(trimmed);
    return url.protocol === "https:" || url.protocol === "http:" ? trimmed : null;
  } catch {
    return null;
  }
}

/** The configuration from the environment. */
export function siteConfig(env: NodeJS.ProcessEnv = process.env): SiteConfig {
  return {
    appUrl: origin(env.APP_URL) ?? "https://app.open-metrics.com",
    docsUrl: origin(env.DOCS_URL) ?? "https://docs.open-metrics.com",
    backendUrl: origin(env.BACKEND_URL),
    statusOrigin: origin(env.STATUS_ORIGIN),
    statusApiOrigin: origin(env.STATUS_API_ORIGIN) ?? origin(env.STATUS_ORIGIN),
  };
}
