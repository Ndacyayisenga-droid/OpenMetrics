/**
 * Where to go after sign-in. Only paths on this site are accepted, so a crafted link cannot send a user
 * elsewhere after signing in (open redirect); anything else falls back to the dashboard.
 */
export function safeCallbackUrl(value: unknown): string {
  if (typeof value !== "string" || !value.startsWith("/") || value.startsWith("//") || value.includes("\\")) return "/";
  try {
    const url = new URL(value, "http://open-metrics.invalid");
    if (url.origin !== "http://open-metrics.invalid" || url.pathname === "/login") return "/";
    return `${url.pathname}${url.search}${url.hash}`;
  } catch {
    return "/";
  }
}
