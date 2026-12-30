import type { BrowserErrorReport } from "@/lib/error-tracking";

/**
 * Reports the dashboard's browser errors to error tracking through this site (src/app/[lang]/(app)/client-errors/
 * route.ts), which sends them without the user's address (src/lib/error-tracking.ts). The report holds the error's
 * type, message and stack only: no page address, user agent or user.
 *
 * At most {@link MAX_REPORTS_PER_PAGE} reports per page load, and the same error once, so a loop that throws does not
 * flood the server.
 */

export const MAX_REPORTS_PER_PAGE = 5;

/** Where reports are posted, on this site. */
export const CLIENT_ERRORS_PATH = "/client-errors";

/** The longest fields of a report; the server refuses longer ones (src/lib/error-tracking.ts). */
export const BROWSER_LIMITS = { type: 100, message: 2_000, stack: 16_000 } as const;

const MAX = BROWSER_LIMITS;

const seen = new Set<string>();

/** What can be reported about a thrown value, cut to the lengths the server accepts. */
export function toReport(error: unknown, source: BrowserErrorReport["source"]): BrowserErrorReport {
  if (error instanceof Error) {
    return {
      source,
      type: (error.name || "Error").slice(0, MAX.type),
      message: error.message.slice(0, MAX.message),
      ...(error.stack ? { stack: error.stack.slice(0, MAX.stack) } : {}),
    };
  }
  return { source, type: "Error", message: String(error).slice(0, MAX.message) };
}

/** Posts the error unless this page has reported it, or {@link MAX_REPORTS_PER_PAGE} errors, already; never throws. */
export function reportBrowserError(
  error: unknown,
  source: BrowserErrorReport["source"],
  send: typeof fetch = fetch,
): void {
  const report = toReport(error, source);
  const key = `${report.type}\n${report.message}\n${report.stack ?? ""}`;
  if (seen.has(key) || seen.size >= MAX_REPORTS_PER_PAGE) return;
  seen.add(key);
  send(CLIENT_ERRORS_PATH, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(report),
    keepalive: true,
    credentials: "same-origin",
  }).catch(() => {});
}

/** For tests: forgets what was reported. */
export function resetReported() {
  seen.clear();
}
