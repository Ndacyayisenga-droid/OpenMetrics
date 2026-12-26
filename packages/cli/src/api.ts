import type { Issue, TrackingEvent } from "./events.js";
import type { EventSchema } from "./schemas.js";

// The two APIs the CLI calls: the event schemas of the Management API with a secret key with schemas:read, and the
// tracking endpoint with a secret key with events:write and the site's tracking key.

/** An answer of the API that is not a success, with its problem details (contracts/problem-details.schema.json). */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | undefined,
    message: string,
    readonly retryAfter?: number,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

/** What the tracking endpoint answered for a batch. */
export interface SendResult {
  accepted: number;
  rejected: Issue[];
  warnings: Issue[];
}

/** Settings of {@link Api}. */
export interface ApiOptions {
  /** Base URL of the API, without /api/v1 or /t/v1. */
  api: string;
  /** A secret API key, om_sk_... */
  apiKey: string;
  /** Attempts for an answer of 429 or 503, which name a time to wait in Retry-After. */
  attempts?: number;
  /** The longest wait between attempts, in milliseconds. */
  maxRetryDelay?: number;
  fetch?: typeof fetch;
  sleep?: (ms: number) => Promise<void>;
}

const USER_AGENT = "openmetrics-cli";

/** Seconds in a Retry-After header of digits; undefined for anything else. */
export function retryAfter(value: string | null): number | undefined {
  return value !== null && /^\d+$/.test(value.trim()) ? Number(value.trim()) : undefined;
}

/** The API's base URL without trailing slashes, or an error for one that is not http or https. */
export function baseUrl(api: string): string {
  let url: URL;
  try {
    url = new URL(api);
  } catch {
    throw new Error(`The API URL ${api} is not an absolute URL.`);
  }
  if (url.protocol != "http:" && url.protocol != "https:") throw new Error("The API URL must be http or https.");
  let end = api.length;
  while (end > 0 && api[end - 1] == "/") end--;
  return api.slice(0, end);
}

/** A client of the Open Metrics API for one secret key. */
export class Api {
  readonly #base: string;
  readonly #apiKey: string;
  readonly #attempts: number;
  readonly #maxRetryDelay: number;
  readonly #fetch: typeof fetch;
  readonly #sleep: (ms: number) => Promise<void>;

  constructor(options: ApiOptions) {
    this.#base = baseUrl(options.api);
    this.#apiKey = options.apiKey;
    this.#attempts = options.attempts ?? 3;
    this.#maxRetryDelay = options.maxRetryDelay ?? 30_000;
    this.#fetch = options.fetch ?? globalThis.fetch;
    this.#sleep = options.sleep ?? ((ms) => new Promise((resolve) => setTimeout(resolve, ms)));
  }

  async #request(path: string, init: RequestInit = {}): Promise<Response> {
    for (let attempt = 1; ; attempt++) {
      let response: Response;
      try {
        response = await this.#fetch(this.#base + path, {
          ...init,
          headers: {
            Accept: "application/json",
            Authorization: `Bearer ${this.#apiKey}`,
            "User-Agent": USER_AGENT,
            ...(init.headers as Record<string, string> | undefined),
          },
        });
      } catch (error) {
        throw new Error(`Could not reach ${this.#base}: ${(error as Error).message}`);
      }
      if (response.ok) return response;
      const wait = retryAfter(response.headers.get("Retry-After"));
      if ((response.status == 429 || response.status == 503) && wait !== undefined && attempt < this.#attempts) {
        await this.#sleep(Math.min(wait * 1000, this.#maxRetryDelay));
        continue;
      }
      return response;
    }
  }

  async #error(response: Response): Promise<ApiError> {
    let problem: { code?: unknown; detail?: unknown; title?: unknown } = {};
    try {
      problem = (await response.json()) as typeof problem;
    } catch {
      // not problem details
    }
    const code = typeof problem.code == "string" ? problem.code : undefined;
    const text =
      typeof problem.detail == "string"
        ? problem.detail
        : typeof problem.title == "string"
          ? problem.title
          : response.statusText;
    return new ApiError(
      response.status,
      code,
      `${response.status}${code ? ` ${code}` : ""}: ${text}`,
      retryAfter(response.headers.get("Retry-After")),
    );
  }

  async #json<T>(path: string): Promise<T> {
    const response = await this.#request(path);
    if (!response.ok) throw await this.#error(response);
    return (await response.json()) as T;
  }

  #schemas(site: string): string {
    return `/api/v1/sites/${encodeURIComponent(site)}/event-schemas`;
  }

  /** The latest version of every event schema of a site, by event name. */
  async listSchemas(site: string): Promise<EventSchema[]> {
    const schemas: EventSchema[] = [];
    let cursor: string | null = null;
    do {
      const query: string = cursor === null ? "?limit=100" : `?limit=100&cursor=${encodeURIComponent(cursor)}`;
      const page: { data: EventSchema[]; next_cursor: string | null } = await this.#json(this.#schemas(site) + query);
      schemas.push(...page.data);
      cursor = page.next_cursor;
    } while (cursor !== null);
    return schemas;
  }

  /** One schema: a version, or the latest without one; undefined if the site has none. */
  async schema(site: string, eventName: string, version?: number): Promise<EventSchema | undefined> {
    const path =
      `${this.#schemas(site)}/${encodeURIComponent(eventName)}` + (version === undefined ? "" : `/versions/${version}`);
    const response = await this.#request(path);
    if (response.status == 404) {
      const error = await this.#error(response);
      // A site that is not found is an error; a schema or version that is not found is an answer.
      if (!(await this.#siteExists(site))) throw error;
      return undefined;
    }
    if (!response.ok) throw await this.#error(response);
    return (await response.json()) as EventSchema;
  }

  readonly #sites = new Map<string, boolean>();

  async #siteExists(site: string): Promise<boolean> {
    let exists = this.#sites.get(site);
    if (exists === undefined) {
      const response = await this.#request(`${this.#schemas(site)}?limit=1`);
      if (!response.ok && response.status != 404) throw await this.#error(response);
      exists = response.ok;
      this.#sites.set(site, exists);
    }
    return exists;
  }

  /** Sends one batch of at most 100 events to the tracking endpoint with the site's tracking key. */
  async send(trackingKey: string, events: TrackingEvent[]): Promise<SendResult> {
    const response = await this.#request("/t/v1/events", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-OM-Key": trackingKey },
      body: JSON.stringify({ events }),
    });
    if (response.status == 202 || response.status == 422) {
      const body = (await response.json()) as {
        accepted?: number;
        rejected?: Issue[];
        warnings?: Issue[];
        code?: string;
        detail?: string;
      };
      if (response.status == 202 || body.code == "events_rejected") {
        const severity = (issues: Issue[] | undefined, level: Issue["severity"]) =>
          (issues ?? []).map((issue) => ({ ...issue, severity: level }));
        return {
          accepted: body.accepted ?? 0,
          rejected: severity(body.rejected, "error"),
          warnings: severity(body.warnings, "warning"),
        };
      }
      throw new ApiError(
        422,
        body.code,
        `422 ${body.code ?? "unprocessable"}: ${body.detail ?? "the request was refused"}`,
      );
    }
    throw await this.#error(response);
  }
}
