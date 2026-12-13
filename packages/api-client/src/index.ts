import createClient, { type Client } from "openapi-fetch";
import type { components, operations, paths } from "./generated/schema";

export type { components, operations, paths };
export { operationExamples, type JsonBody, type OperationSuccessBody } from "./generated/examples";

/** Every schema of the contract, for example `Schemas["Site"]`. */
export type Schemas = components["schemas"];
/** RFC 9457 problem details, the body of every 4xx and 5xx response. */
export type ProblemDetails = Schemas["ProblemDetails"];
/** The typed client: `client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id } } })`. */
export type ApiClient = Client<paths>;

export interface ApiClientOptions {
  /** Origin of the backend, for example `http://localhost:8080`. Paths in the contract start with `/api/v1`. */
  baseUrl: string;
  /**
   * Returns the signed-in user's OIDC access token, called before every request. Use the client
   * on the server only (route handlers, server actions, Server Components): the browser never
   * holds API tokens (docs/ARCHITECTURE.md, section 5.7).
   */
  getAccessToken?: () => string | undefined | Promise<string | undefined>;
  /** Headers sent with every request. */
  headers?: Record<string, string>;
  /** A fetch implementation, for tests or instrumentation; it receives a `Request`. Defaults to the global fetch. */
  fetch?: (request: Request) => Promise<Response>;
}

/** Creates a typed client for the Open Metrics Management and Stats APIs. */
export function createApiClient({ baseUrl, getAccessToken, headers, fetch }: ApiClientOptions): ApiClient {
  const client = createClient<paths>({
    baseUrl,
    headers,
    // Look up the global fetch per request, so it can be replaced after the client is created (MSW, tests).
    fetch: fetch ?? ((request) => globalThis.fetch(request)),
    // The contract sends lists as one comma-separated value (style form, explode false),
    // for example metrics=visitors,pageviews.
    querySerializer: { array: { style: "form", explode: false } },
  });
  if (getAccessToken) {
    client.use({
      async onRequest({ request }) {
        const token = await getAccessToken();
        if (token) request.headers.set("Authorization", `Bearer ${token}`);
        return request;
      },
    });
  }
  return client;
}

/** True if `value` looks like an RFC 9457 problem-details body from this API. */
export function isProblemDetails(value: unknown): value is ProblemDetails {
  if (typeof value !== "object" || value === null) return false;
  const v = value as Record<string, unknown>;
  return typeof v.type === "string" && typeof v.status === "number" && typeof v.code === "string";
}

/** Thrown by `unwrap` for every 4xx and 5xx response. */
export class ApiError extends Error {
  readonly status: number;
  /** The reason code from contracts/reason-codes.yaml, or `unknown` if the body was not problem details. */
  readonly code: string;
  /** The problem-details body, if the response had one. */
  readonly problem: ProblemDetails | undefined;
  /** The X-Request-Id of the response, to quote in support requests and logs. */
  readonly requestId: string | undefined;

  constructor(response: Response, body: unknown) {
    const problem = isProblemDetails(body) ? body : undefined;
    super(problem ? `${problem.status} ${problem.code}: ${problem.title}` : `HTTP ${response.status}`);
    this.name = "ApiError";
    this.status = response.status;
    this.code = problem?.code ?? "unknown";
    this.problem = problem;
    this.requestId = problem?.request_id ?? response.headers.get("X-Request-Id") ?? undefined;
  }
}

/**
 * Returns the response data of a client call, or throws an `ApiError` for an error response.
 *
 * ```ts
 * const site = await unwrap(client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id } } }));
 * ```
 */
export async function unwrap<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  const { data, error, response } = await call;
  if (!response.ok) throw new ApiError(response, error);
  return data as T;
}
