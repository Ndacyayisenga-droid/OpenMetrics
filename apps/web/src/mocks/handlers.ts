import { operationExamples, type OperationSuccessBody, type ProblemDetails } from "@openmetrics/api-client";
import { http, HttpResponse, type HttpHandler } from "msw";
import { seeds } from "@/mocks/seeds";
import { trackingHandler } from "@/mocks/tracking";

type OperationId = keyof typeof operationExamples;

export interface SeedRequest {
  /** Path parameters by name, for example `site_id`. */
  params: Record<string, string>;
  query: URLSearchParams;
}

/**
 * Responses that replace the contract's examples, per operation. Return `undefined` for a
 * resource that does not exist, and the handler answers `404 not_found`.
 */
export type SeedResolvers = {
  [Op in OperationId]?: (request: SeedRequest) => OperationSuccessBody[Op] | undefined;
};

const notFound: ProblemDetails = {
  type: "https://docs.open-metrics.com/problems/not_found",
  title: "Resource not found",
  status: 404,
  code: "not_found",
  request_id: "mock",
};

/** `/api/v1/sites/{site_id}` → `*\/api/v1/sites/:site_id`, matching any backend origin. */
const toMswPath = (path: string) => `*${path.replace(/\{(\w+)\}/g, ":$1")}`;

/**
 * One handler per operation of contracts/openapi.yaml, generated from the contract's examples
 * (`operationExamples` in @openmetrics/api-client). Seeds override the examples where the
 * prototype needs richer data. Used by `pnpm dev` (API_MOCKING=enabled) and by the tests.
 */
export function createHandlers(overrides: SeedResolvers = seeds): HttpHandler[] {
  return (Object.keys(operationExamples) as OperationId[]).map((operationId) => {
    const operation: { method: string; path: string; status: number; examples?: Record<string, unknown> } =
      operationExamples[operationId];
    const seed = overrides[operationId] as ((request: SeedRequest) => unknown) | undefined;
    const method = operation.method as "get" | "post" | "patch" | "put" | "delete";

    return http[method](toMswPath(operation.path), ({ request, params }) => {
      const body = seed
        ? seed({ params: params as Record<string, string>, query: new URL(request.url).searchParams })
        : Object.values(operation.examples ?? {})[0];
      if (seed && body === undefined) {
        return HttpResponse.json(notFound, { status: 404, headers: { "Content-Type": "application/problem+json" } });
      }
      if (body === undefined) return new HttpResponse(null, { status: operation.status });
      return HttpResponse.json(body, { status: operation.status });
    });
  });
}

/** The contract's operations, and the tracking endpoint, which contracts/tracking-protocol.schema.json defines (src/mocks/tracking.ts). */
export const handlers: HttpHandler[] = [...createHandlers(), trackingHandler];
