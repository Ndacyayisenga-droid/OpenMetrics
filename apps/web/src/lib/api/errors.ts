import type { MessageKey } from "@/lib/messages";

// What a failed backend call may tell the browser. Next.js replaces the message of an error from a
// Server Component in production and passes only its `digest` to error.tsx, keeping a digest the
// error already has. So src/lib/api/backend.ts puts the reason code and the request id there, and
// RouteError picks the message for the code: no message text, detail or stack reaches the browser.

/** Our failure when the backend could not be reached at all (no response). Not a reason code of the API. */
export const BACKEND_UNREACHABLE = "backend_unreachable";

const PREFIX = "om-api";
const DIGEST = /^om-api:([a-z_]{1,64}):([A-Za-z0-9._-]{1,64})$/;

/** The digest for a failed backend call: `om-api:<code>:<reference>`. Characters outside the safe set are dropped. */
export function apiErrorDigest(code: string, reference: string): string {
  const safeCode = code.replace(/[^a-z_]/g, "").slice(0, 64) || "unknown";
  const safeReference = reference.replace(/[^A-Za-z0-9._-]/g, "").slice(0, 64) || "none";
  return `${PREFIX}:${safeCode}:${safeReference}`;
}

/** The reason code and reference of a digest made by `apiErrorDigest`, or undefined for any other digest. */
export function parseApiErrorDigest(digest: string | undefined): { code: string; reference: string } | undefined {
  const match = digest ? DIGEST.exec(digest) : null;
  return match ? { code: match[1], reference: match[2] } : undefined;
}

const unavailable = { title: "error.api.unavailable.title", text: "error.api.unavailable.text" } as const;

/** Messages for the reason codes a page load can meet; every other code gets the general error message. */
const messages: Record<string, { title: MessageKey; text: MessageKey }> = {
  account_disabled: { title: "error.api.account_disabled.title", text: "error.api.account_disabled.text" },
  forbidden: { title: "error.api.forbidden.title", text: "error.api.forbidden.text" },
  not_found: { title: "error.api.not_found.title", text: "error.api.not_found.text" },
  rate_limited: { title: "error.api.rate_limited.title", text: "error.api.rate_limited.text" },
  query_too_expensive: { title: "error.api.query_too_expensive.title", text: "error.api.query_too_expensive.text" },
  internal_error: unavailable,
  service_unavailable: unavailable,
  [BACKEND_UNREACHABLE]: unavailable,
};

/** The title and text for a failed backend call with this reason code. */
export function apiErrorMessages(code: string): { title: MessageKey; text: MessageKey } {
  return Object.hasOwn(messages, code) ? messages[code] : { title: "error.title", text: "error.text" };
}
