import "server-only";

const DEFAULT_WEBSITE_URL = "https://open-metrics.com";

/**
 * The public website with the legal pages (none yet: issues.md, entry 101), from `WEBSITE_URL`; read at request time so
 * that one image serves every environment. An invalid or non-HTTP value falls back to the default.
 */
export function websiteUrl(value: string | undefined = process.env.WEBSITE_URL): string {
  const trimmed = value?.trim().replace(/\/+$/, "");
  if (!trimmed) return DEFAULT_WEBSITE_URL;
  try {
    const url = new URL(trimmed);
    return url.protocol === "https:" || url.protocol === "http:" ? trimmed : DEFAULT_WEBSITE_URL;
  } catch {
    return DEFAULT_WEBSITE_URL;
  }
}
