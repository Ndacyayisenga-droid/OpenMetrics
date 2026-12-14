import "server-only";

import { ApiError, createApiClient, isProblemDetails, unwrap, type ApiClient, type ApiClientOptions } from "@openmetrics/api-client";
import { redirect, unstable_rethrow } from "next/navigation";
import { apiErrorDigest, BACKEND_UNREACHABLE } from "@/lib/api/errors";

// The one way the web app calls the backend (docs/ARCHITECTURE.md, section 5.7): on the server, with the
// signed-in user's access token, logging every failed call, and turning failures into errors that
// error.tsx can explain without showing internals.

/** Where failed calls are logged; the server console unless a test passes its own. */
export type BackendLog = Pick<Console, "warn" | "error">;

export interface BackendClientOptions extends Pick<ApiClientOptions, "baseUrl" | "getAccessToken" | "fetch"> {
  log?: BackendLog;
}

/**
 * The backend's origin from `BACKEND_URL`, read on the server at request time (not by next.config.ts, so it
 * is a runtime setting, not a build argument). Development falls back to the local backend; a production
 * server without it refuses to guess.
 */
export function backendUrl(env: Record<string, string | undefined> = process.env): string {
  if (env.BACKEND_URL) return env.BACKEND_URL;
  if (env.NODE_ENV === "production") {
    throw new Error("BACKEND_URL is not set. Set it to the backend's origin, for example https://api.example.com.");
  }
  return "http://localhost:8080";
}

/** The generated client with the access token and logging of every failed call. */
export function createBackendClient({ log = console, ...options }: BackendClientOptions): ApiClient {
  const client = createApiClient(options);
  client.use({
    async onResponse({ request, response, schemaPath }) {
      if (response.ok) return;
      const body: unknown = await response
        .clone()
        .json()
        .catch(() => undefined);
      const line = `Backend ${request.method} ${schemaPath} → ${response.status}: ${summary(body, response)}`;
      if (response.status >= 500) log.error(line);
      else log.warn(line);
    },
    onError({ request, schemaPath, error }) {
      log.error(`Backend ${request.method} ${schemaPath} failed: ${error instanceof Error ? error.message : String(error)}`);
    },
  });
  return client;
}

/**
 * The data of a backend call. Otherwise:
 * - 401: the backend refused the access token (revoked, or the session ended at the identity provider),
 *   so the user signs in again;
 * - any other error response: the `ApiError`, with a digest naming its reason code and request id;
 * - no response at all: an error with the code `backend_unreachable`.
 */
export async function callBackend<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  try {
    return await unwrap(call);
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.status === 401) redirect("/login?error=SessionExpired");
      throw Object.assign(error, { digest: apiErrorDigest(error.code, error.requestId ?? fingerprint(error)) });
    }
    const unreachable = new Error("The backend could not be reached", { cause: error });
    throw Object.assign(unreachable, { digest: apiErrorDigest(BACKEND_UNREACHABLE, fingerprint(error)) });
  }
}

/** Reason code, title, detail, request id and the number of field errors: problem details never carry submitted values. */
function summary(body: unknown, response: Response): string {
  if (!isProblemDetails(body)) {
    const requestId = response.headers.get("X-Request-Id");
    return `no problem details (${response.headers.get("Content-Type") ?? "no content type"})${requestId ? ` request_id=${requestId}` : ""}`;
  }
  const parts = [`${body.code} "${body.title}"`];
  if (body.detail) parts.push(`detail="${body.detail}"`);
  if (body.request_id) parts.push(`request_id=${body.request_id}`);
  if (body.errors?.length) parts.push(`field_errors=${body.errors.length}`);
  return parts.join(" ");
}

/** A short stable reference for an error without a request id, so different failures get different digests. */
function fingerprint(error: unknown): string {
  const text = error instanceof Error ? `${error.message}${error.stack ?? ""}` : String(error);
  let hash = 5381;
  for (let i = 0; i < text.length; i++) hash = ((hash << 5) + hash + text.charCodeAt(i)) | 0;
  return `e${(hash >>> 0).toString(36)}`;
}
