import { ApiError } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";

const apiError = (status: number, code: string) =>
  new ApiError(new Response(null, { status }), {
    type: `https://docs.open-metrics.com/problems/${code}`,
    title: code,
    status,
    code,
    request_id: "test",
  });

describe("keepsIdempotencyKey", () => {
  it.each([
    ["a network error", new TypeError("fetch failed"), true],
    ["a server error", apiError(500, "internal_error"), true],
    ["503", apiError(503, "service_unavailable"), true],
    ["a rate limit", apiError(429, "rate_limited"), true],
    ["a request still running", apiError(409, "idempotency_key_in_use"), true],
    ["a conflict with the data", apiError(409, "conflict"), false],
    ["a validation error", apiError(422, "validation_failed"), false],
    ["a refusal", apiError(403, "forbidden"), false],
    ["a missing site", apiError(404, "not_found"), false],
  ])("after %s keeps the key: %s", (_, error, expected) => {
    expect(keepsIdempotencyKey(error)).toBe(expected);
  });
});
