import { ApiError } from "@openmetrics/api-client";

/**
 * Whether the backend does not serve this endpoint yet: `404` with `unknown_endpoint` (or, from older
 * backends, without a reason code), as opposed to a resource that does not exist (`404 not_found`, which still
 * fails the page).
 *
 * The stats API (#59, #60) and the usage API (#66) come after the pages that read them, so until then those
 * pages show no data instead of an error. TODO(P1-29, #59; P1-36, #66): remove once both APIs exist.
 */
export function isMissingEndpoint(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404 && error.code !== "not_found";
}
