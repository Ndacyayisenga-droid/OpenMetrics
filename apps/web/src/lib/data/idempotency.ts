import { ApiError } from "@openmetrics/api-client";

/**
 * Whether a write that failed may be sent again with the same Idempotency-Key (contracts/reason-codes.md,
 * "Client handling"). The backend stores no answer after a network error, a server error, `429` or
 * `409 idempotency_key_in_use`, so the same key then still applies the write at most once. Every other answer is
 * stored with the key for 24 hours and replayed, so the next attempt needs a new key, or it gets the same error.
 */
export function keepsIdempotencyKey(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  return error.status >= 500 || error.status === 429 || error.code === "idempotency_key_in_use";
}
