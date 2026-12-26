import { mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterAll, describe, expect, it } from "vitest";
import { Api, baseUrl, retryAfter } from "../src/api.js";
import { main, properties, propertyValue, type Io } from "../src/main.js";
import type { EventSchema } from "../src/schemas.js";

const SITE = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";
const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";
const SECRET = "om_sk_" + "a".repeat(40);
const API = "https://api.example.com";

const dir = mkdtempSync(join(tmpdir(), "openmetrics-cli-"));
afterAll(() => rmSync(dir, { recursive: true, force: true }));

function file(name: string, content: unknown): string {
  const path = join(dir, name);
  writeFileSync(path, typeof content == "string" ? content : JSON.stringify(content));
  return path;
}

const SIGNUP_V1: EventSchema = {
  event_name: "signup",
  version: 1,
  description: null,
  properties: [{ path: "plan", type: "string", required: false, allowed_values: null, description: null }],
  created_at: "2026-12-26T10:00:00Z",
};
const SIGNUP: EventSchema = {
  ...SIGNUP_V1,
  version: 2,
  properties: [{ path: "plan", type: "string", required: true, allowed_values: ["free", "pro"], description: null }],
};

type Call = { method: string; url: string; headers: Record<string, string>; body?: unknown };

function problem(status: number, code: string, detail: string, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify({ status, code, detail }), {
    status,
    headers: { "Content-Type": "application/problem+json", ...headers },
  });
}

/** A fake API: the schemas of one site, and a tracking endpoint that answers with the handler. */
function fakeApi(
  options: {
    schemas?: EventSchema[];
    track?: (events: { event_id: string; name: string }[], call: number) => Response;
    pageSize?: number;
    status?: number;
  } = {},
) {
  const calls: Call[] = [];
  const schemas = options.schemas ?? [SIGNUP_V1, SIGNUP];
  const latest = [...new Map(schemas.map((s) => [s.event_name, s])).values()];
  let tracked = 0;
  const fetch = async (input: string | URL | Request, init?: RequestInit): Promise<Response> => {
    const url = new URL(String(input));
    const headers = (init?.headers ?? {}) as Record<string, string>;
    const body = init?.body ? (JSON.parse(String(init.body)) as unknown) : undefined;
    calls.push({ method: init?.method ?? "GET", url: url.pathname + url.search, headers, ...(body ? { body } : {}) });
    if (options.status) return problem(options.status, "unauthenticated", "The API key is not valid.");
    if (url.pathname == "/t/v1/events") {
      const events = (body as { events: { event_id: string; name: string }[] }).events;
      return (
        options.track?.(events, tracked++) ??
        Response.json({ accepted: events.length, rejected: [], warnings: [] }, { status: 202 })
      );
    }
    const match = /^\/api\/v1\/sites\/([^/]+)\/event-schemas(?:\/([^/]+)(?:\/versions\/(\d+))?)?$/.exec(url.pathname);
    if (!match || match[1] != SITE) return problem(404, "not_found", "The site was not found.");
    if (match[2] === undefined) {
      const size = options.pageSize ?? 100;
      const start = Number(url.searchParams.get("cursor") ?? 0);
      const data = latest.slice(start, start + size);
      return Response.json({ data, next_cursor: start + size < latest.length ? String(start + size) : null });
    }
    const name = decodeURIComponent(match[2]);
    const found =
      match[3] === undefined
        ? latest.find((s) => s.event_name == name)
        : schemas.find((s) => s.event_name == name && s.version == Number(match[3]));
    return found ? Response.json(found) : problem(404, "not_found", "The event schema was not found.");
  };
  return { fetch: fetch as typeof globalThis.fetch, calls };
}

function io(fetch?: typeof globalThis.fetch, env: Record<string, string> = {}) {
  const out: string[] = [];
  const err: string[] = [];
  const sleeps: number[] = [];
  const value: Io = {
    env: { OPENMETRICS_API_KEY: SECRET, OPENMETRICS_API: API, ...env },
    out: (text) => out.push(text),
    err: (text) => err.push(text),
    ...(fetch ? { fetch } : {}),
    sleep: async (ms) => void sleeps.push(ms),
    now: () => Date.parse("2026-12-26T10:00:00Z"),
    version: "1.2.3",
  };
  return Object.assign(value, { output: out, errors: err, sleeps });
}

describe("main", () => {
  it("prints the help and the version", async () => {
    const help = io();
    expect(await main(["--help"], help)).toBe(0);
    expect(help.output.join("\n")).toContain("Usage: openmetrics <command>");
    const none = io();
    expect(await main([], none)).toBe(2);
    expect(none.output.join("\n")).toContain("Usage: openmetrics <command>");
    const version = io();
    expect(await main(["-v"], version)).toBe(0);
    expect(version.output).toEqual(["1.2.3"]);
  });

  it("refuses an unknown command or option", async () => {
    const unknown = io();
    expect(await main(["deploy"], unknown)).toBe(2);
    expect(unknown.errors).toEqual(["openmetrics: Unknown command deploy. Run openmetrics --help."]);
    const option = io();
    expect(await main(["validate", "--api-key", "x"], option)).toBe(2);
    expect(option.errors[0]).toMatch(/^openmetrics: Unknown option '--api-key'/);
  });
});

describe("validate", () => {
  const valid = file("valid.json", { events: [{ event_id: ID, name: "signup", properties: { plan: "pro" } }] });
  const broken = file("broken.json", [
    { name: "signup", properties: { plan: "gold" } },
    { name: "signup", schema_version: 1 },
    { name: "unknown" },
    { name: "pageview", url: "https://shop.example.com/" },
    { name: "bad name" },
    { name: "signup", schema_version: 7 },
  ]);

  it("checks the tracking protocol without a site and calls no API", async () => {
    const api = fakeApi();
    const run = io(api.fetch, { OPENMETRICS_API_KEY: "" });
    expect(await main(["validate", valid, broken], run)).toBe(1);
    expect(api.calls).toEqual([]);
    expect(run.output).toEqual([
      `${broken}: event 4 (bad name): error invalid_event_name at /events/4/name: name must match pattern "^[A-Za-z0-9_.:-]{1,120}$".`,
      "7 events checked against the tracking protocol: 1 error, 0 warnings.",
      "Give --site to check the events against the site's event schemas too.",
    ]);
  });

  it("checks the event schemas of the site in enforce mode", async () => {
    const api = fakeApi();
    const run = io(api.fetch);
    expect(await main(["validate", valid, broken, "--site", SITE], run)).toBe(1);
    expect(run.output).toEqual([
      `${broken}: event 0 (signup): error schema_violation at /events/0/properties/plan: The property plan has a value that schema version 2 does not allow.`,
      `${broken}: event 2 (unknown): error unknown_event at /events/2/name: No schema is registered for this event name, and the environment's validation mode is enforce.`,
      `${broken}: event 4 (bad name): error invalid_event_name at /events/4/name: name must match pattern "^[A-Za-z0-9_.:-]{1,120}$".`,
      `${broken}: event 5 (signup): error schema_violation at /events/5/schema_version: The event's schema has no version with this number.`,
      `7 events checked against the tracking protocol and the event schemas of site ${SITE} (enforce): 4 errors, 0 warnings.`,
    ]);
    expect(api.calls.every((call) => call.headers.Authorization == `Bearer ${SECRET}`)).toBe(true);
    expect(api.calls.map((call) => call.url)).toEqual([
      `/api/v1/sites/${SITE}/event-schemas/signup`,
      `/api/v1/sites/${SITE}/event-schemas/signup/versions/1`,
      `/api/v1/sites/${SITE}/event-schemas/unknown`,
      `/api/v1/sites/${SITE}/event-schemas?limit=1`,
      `/api/v1/sites/${SITE}/event-schemas/signup/versions/7`,
    ]);
  });

  it("warns in warn mode and passes", async () => {
    const run = io(fakeApi().fetch);
    expect(await main(["validate", broken, "--site", SITE, "--mode", "warn"], run)).toBe(1);
    expect(run.output.filter((line) => line.includes("schema_warning"))).toHaveLength(2);
    expect(run.output.some((line) => line.includes("unknown_event"))).toBe(false);
    const passing = io(fakeApi().fetch);
    expect(
      await main(
        ["validate", file("warn.json", [{ name: "signup" }, { name: "other" }]), "--site", SITE, "--mode", "warn"],
        passing,
      ),
    ).toBe(0);
    expect(passing.output.at(-1)).toContain("0 errors, 1 warning.");
  });

  it("prints JSON", async () => {
    const run = io(fakeApi().fetch);
    expect(await main(["validate", valid, "--site", SITE, "--json"], run)).toBe(0);
    expect(JSON.parse(run.output.join("\n"))).toEqual({
      valid: true,
      schemas: true,
      mode: "enforce",
      files: [{ file: valid, events: 1, issues: [] }],
    });
  });

  it("refuses what it cannot run", async () => {
    const cases: [string[], Record<string, string>, string][] = [
      [["validate"], {}, "openmetrics: Name the files to validate."],
      [["validate", valid, "--mode", "strict"], {}, "openmetrics: --mode is enforce or warn."],
      [["validate", join(dir, "missing.json")], {}, `openmetrics: ${join(dir, "missing.json")}: ENOENT`],
      [["validate", file("text.txt", "events")], {}, "text.txt: not JSON: "],
      [
        ["validate", valid, "--site", SITE],
        { OPENMETRICS_API_KEY: "" },
        "openmetrics: Set OPENMETRICS_API_KEY to a secret API key (om_sk_...).",
      ],
      [
        ["validate", valid, "--site", SITE],
        { OPENMETRICS_API_KEY: "om_pk_x" },
        "openmetrics: OPENMETRICS_API_KEY must be a secret API key (om_sk_...).",
      ],
      [
        ["validate", valid, "--site", SITE],
        { OPENMETRICS_API: "" },
        "openmetrics: Give the API's base URL with --api or OPENMETRICS_API.",
      ],
      [["validate", valid, "--site", SITE, "--api", "ftp://x"], {}, "openmetrics: The API URL must be http or https."],
      [
        ["validate", valid, "--site", "other"],
        {},
        "openmetrics: the API answered 404 not_found: The site was not found.",
      ],
    ];
    for (const [argv, env, message] of cases) {
      const run = io(fakeApi().fetch, env);
      expect(await main(argv, run), argv.join(" ")).toBe(2);
      expect(run.errors[0], argv.join(" ")).toContain(message);
    }
  });

  it("tells a refused key", async () => {
    const run = io(fakeApi({ status: 401 }).fetch);
    expect(await main(["validate", valid, "--site", SITE], run)).toBe(2);
    expect(run.errors).toEqual(["openmetrics: the API answered 401 unauthenticated: The API key is not valid."]);
  });
});

describe("send", () => {
  it("sends an event of --name with its properties, an event_id and a timestamp", async () => {
    const api = fakeApi();
    const run = io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_0123456789abcdef" });
    expect(
      await main(
        [
          "send",
          "--name",
          "signup",
          "-p",
          "plan=pro",
          "-p",
          "seats=3",
          "-p",
          "cart.total=49.90",
          "-p",
          'zip="01234"',
          "--url",
          "https://shop.example.com/",
          "--schema-version",
          "2",
        ],
        run,
      ),
    ).toBe(0);
    expect(api.calls).toHaveLength(1);
    const [call] = api.calls;
    expect(call?.method).toBe("POST");
    expect(call?.url).toBe("/t/v1/events");
    expect(call?.headers).toMatchObject({
      Authorization: `Bearer ${SECRET}`,
      "X-OM-Key": "om_pk_0123456789abcdef",
      "Content-Type": "application/json",
    });
    expect(call?.body).toEqual({
      events: [
        {
          event_id: expect.stringMatching(/^01a2b1ca-fd00-7/),
          name: "signup",
          url: "https://shop.example.com/",
          schema_version: 2,
          properties: { plan: "pro", seats: 3, cart: { total: 49.9 }, zip: "01234" },
          timestamp: "2026-12-26T10:00:00.000Z",
        },
      ],
    });
    expect(run.output).toEqual(["1 of 1 event accepted, 0 rejected, 0 warnings."]);
  });

  it("sends the events of files in batches of 100 and reports by file", async () => {
    const events = Array.from({ length: 150 }, (_, i) => ({
      name: "signup",
      properties: { i },
      timestamp: "2026-12-26T09:00:00Z",
    }));
    const first = file("many.json", events.slice(0, 120));
    const second = file("more.json", { events: events.slice(120) });
    const api = fakeApi({
      track: (batch, call) =>
        call == 1
          ? Response.json(
              {
                accepted: batch.length - 1,
                rejected: [
                  {
                    index: 25,
                    event_id: batch[25]?.event_id,
                    code: "schema_violation",
                    pointer: "/events/25/properties/plan",
                    detail: "The property plan is required by schema version 2.",
                  },
                ],
                warnings: [
                  {
                    index: 0,
                    event_id: batch[0]?.event_id,
                    code: "value_truncated",
                    pointer: "/events/0/properties/i",
                    detail: "The value was cut to 1024 characters.",
                  },
                ],
              },
              { status: 202 },
            )
          : Response.json({ accepted: batch.length, rejected: [], warnings: [] }, { status: 202 }),
    });
    const run = io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" });
    expect(await main(["send", first, second], run)).toBe(1);
    expect(api.calls.map((call) => (call.body as { events: unknown[] }).events.length)).toEqual([100, 50]);
    expect((api.calls[0]?.body as { events: { timestamp: string }[] }).events[0]?.timestamp).toBe(
      "2026-12-26T09:00:00Z",
    );
    expect(run.output).toEqual([
      `${first}: event 100 (signup): warning value_truncated at /events/100/properties/i: The value was cut to 1024 characters.`,
      `${second}: event 125 (signup): error schema_violation at /events/125/properties/plan: The property plan is required by schema version 2.`,
      "149 of 150 events accepted, 1 rejected, 1 warning.",
    ]);
  });

  it("reports a batch the server rejected as a whole", async () => {
    const api = fakeApi({
      track: (batch) =>
        new Response(
          JSON.stringify({
            status: 422,
            code: "events_rejected",
            accepted: 0,
            warnings: [],
            rejected: [
              {
                index: 0,
                event_id: batch[0]?.event_id,
                code: "unknown_event",
                pointer: "/events/0/name",
                detail: "No schema.",
              },
            ],
          }),
          { status: 422, headers: { "Content-Type": "application/problem+json" } },
        ),
    });
    const run = io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" });
    expect(await main(["send", "--name", "other", "--json"], run)).toBe(1);
    const result = JSON.parse(run.output.join("\n")) as {
      accepted: number;
      rejected: { code: string; severity: string }[];
      event_ids: string[];
    };
    expect(result.accepted).toBe(0);
    expect(result.rejected).toEqual([expect.objectContaining({ code: "unknown_event", severity: "error" })]);
    expect(result.event_ids).toHaveLength(1);
  });

  it("retries 429 and 503 after Retry-After with the same events", async () => {
    const api = fakeApi({
      track: (batch, call) =>
        call == 0
          ? problem(503, "service_unavailable", "Try again.", { "Retry-After": "2" })
          : call == 1
            ? problem(429, "rate_limited", "Slow down.", { "Retry-After": "120" })
            : Response.json({ accepted: batch.length, rejected: [], warnings: [] }, { status: 202 }),
    });
    const run = io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" });
    expect(await main(["send", "--name", "signup"], run)).toBe(0);
    expect(run.sleeps).toEqual([2000, 30000]);
    const ids = api.calls.map((call) => (call.body as { events: { event_id: string }[] }).events[0]?.event_id);
    expect(new Set(ids).size).toBe(1);
  });

  it("gives up after three attempts and on answers without Retry-After", async () => {
    const busy = fakeApi({ track: () => problem(503, "service_unavailable", "Try again.", { "Retry-After": "1" }) });
    const run = io(busy.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" });
    expect(await main(["send", "--name", "signup"], run)).toBe(2);
    expect(busy.calls).toHaveLength(3);
    expect(run.errors).toEqual(["openmetrics: the API answered 503 service_unavailable: Try again."]);
    const down = fakeApi({ track: () => problem(503, "service_unavailable", "Down.") });
    expect(await main(["send", "--name", "signup"], io(down.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" }))).toBe(2);
    expect(down.calls).toHaveLength(1);
  });

  it("sends nothing when an event breaks the tracking protocol", async () => {
    const api = fakeApi();
    const run = io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_x" });
    const events = file("invalid.json", [
      { name: "signup" },
      { name: "signup", properties: { a: { b: { c: { d: 1 } } } } },
    ]);
    expect(await main(["send", events], run)).toBe(1);
    expect(api.calls).toEqual([]);
    expect(run.errors).toEqual([
      `${events}: event 1 (signup): error nesting_too_deep at /events/1/properties/a/b/c: Properties nest at most 3 levels.`,
      "Nothing was sent: 1 event does not match the tracking protocol.",
    ]);
  });

  it("prints the request bodies of a dry run without keys", async () => {
    const api = fakeApi();
    const run = io(api.fetch, { OPENMETRICS_API_KEY: "" });
    expect(await main(["send", "--name", "signup", "-p", "plan=pro", "--dry-run"], run)).toBe(0);
    expect(api.calls).toEqual([]);
    expect(JSON.parse(run.output.join("\n"))).toEqual({
      events: [
        {
          event_id: expect.any(String),
          name: "signup",
          properties: { plan: "pro" },
          timestamp: "2026-12-26T10:00:00.000Z",
        },
      ],
    });
  });

  it("refuses what it cannot run", async () => {
    const events = file("one.json", { name: "signup" });
    const cases: [string[], Record<string, string>, string][] = [
      [["send"], {}, "openmetrics: Name the files to send, or give --name."],
      [["send", events, "--name", "signup"], {}, "openmetrics: Give either files or --name, not both."],
      [["send", events, "-p", "a=1"], {}, "openmetrics: -p, --url and --schema-version go with --name."],
      [["send", "--name", "signup", "-p", "plan"], {}, "openmetrics: -p plan is not key=value."],
      [["send", "--name", "signup", "-p", "=pro"], {}, "openmetrics: -p =pro is not key=value."],
      [
        ["send", "--name", "signup", "-p", "a=1", "-p", "a.b=2"],
        {},
        "openmetrics: -p a.b=2 nests below a property that has a value.",
      ],
      [["send", "--name", "signup", "--schema-version", "two"], {}, "openmetrics: --schema-version is a whole number."],
      [
        ["send", "--name", "signup"],
        {},
        "openmetrics: Give the site's tracking key with --tracking-key or OPENMETRICS_TRACKING_KEY.",
      ],
      [
        ["send", "--name", "signup", "--tracking-key", "om_pk_x"],
        { OPENMETRICS_API_KEY: "" },
        "openmetrics: Set OPENMETRICS_API_KEY",
      ],
    ];
    for (const [argv, env, message] of cases) {
      const run = io(fakeApi().fetch, env);
      expect(await main(argv, run), argv.join(" ")).toBe(2);
      expect(run.errors[0], argv.join(" ")).toContain(message);
    }
  });

  it("reads the tracking key of the option before the environment's", async () => {
    const api = fakeApi();
    expect(
      await main(
        ["send", "--name", "signup", "--tracking-key", "om_pk_option"],
        io(api.fetch, { OPENMETRICS_TRACKING_KEY: "om_pk_env" }),
      ),
    ).toBe(0);
    expect(api.calls[0]?.headers["X-OM-Key"]).toBe("om_pk_option");
  });
});

describe("pull-types", () => {
  it("writes the types of every schema of the site, page by page", async () => {
    const schemas: EventSchema[] = Array.from({ length: 5 }, (_, i) => ({ ...SIGNUP, event_name: `event_${i}` }));
    const api = fakeApi({ schemas, pageSize: 2 });
    const out = join(dir, "events.ts");
    const run = io(api.fetch);
    expect(await main(["pull-types", "--site", SITE, "--out", out], run)).toBe(0);
    expect(api.calls.map((call) => call.url)).toEqual([
      `/api/v1/sites/${SITE}/event-schemas?limit=100`,
      `/api/v1/sites/${SITE}/event-schemas?limit=100&cursor=2`,
      `/api/v1/sites/${SITE}/event-schemas?limit=100&cursor=4`,
    ]);
    const source = readFileSync(out, "utf8");
    expect(source.match(/^ {2}event_\d: \{$/gm)).toHaveLength(5);
    expect(run.output).toEqual([`Wrote the types of 5 event schemas to ${out}.`]);
  });

  it("prints the types without --out", async () => {
    const run = io(fakeApi().fetch);
    expect(await main(["pull-types", "--site", SITE, "--api", `${API}///`], run)).toBe(0);
    expect(run.output.join("\n")).toContain('plan: "free" | "pro";');
  });

  it("refuses what it cannot run", async () => {
    const noSite = io(fakeApi().fetch);
    expect(await main(["pull-types"], noSite)).toBe(2);
    expect(noSite.errors).toEqual(["openmetrics: Give the site with --site."]);
    const files = io(fakeApi().fetch);
    expect(await main(["pull-types", "x.json", "--site", SITE], files)).toBe(2);
    const missing = io(fakeApi().fetch);
    expect(await main(["pull-types", "--site", "other"], missing)).toBe(2);
    expect(missing.errors).toEqual(["openmetrics: the API answered 404 not_found: The site was not found."]);
  });
});

describe("properties", () => {
  it("reads values as JSON when they parse", () => {
    expect(propertyValue("pro")).toBe("pro");
    expect(propertyValue("3")).toBe(3);
    expect(propertyValue("true")).toBe(true);
    expect(propertyValue("null")).toBeNull();
    expect(propertyValue('["a","b"]')).toEqual(["a", "b"]);
    expect(propertyValue('"3"')).toBe("3");
    expect(propertyValue("")).toBe("");
  });

  it("refuses the names of the object machinery, so Object.prototype stays unchanged", () => {
    for (const key of ["__proto__.polluted", "a.__proto__.polluted", "constructor.prototype.polluted", "a.prototype", "__proto__"]) {
      expect(() => properties([`${key}=1`]), key).toThrow("which is not allowed");
    }
    expect(({} as { polluted?: unknown }).polluted).toBeUndefined();
    expect(properties(["toString.x=1", "hasOwnProperty=2"])).toEqual({ toString: { x: 1 }, hasOwnProperty: 2 });
  });

  it("nests dotted keys and keeps = in values", () => {
    expect(properties(["a.b.c=1", "a.b.d=x", "e=f=g"])).toEqual({ a: { b: { c: 1, d: "x" } }, e: "f=g" });
  });
});

describe("Api", () => {
  it("cuts trailing slashes and refuses other URLs", () => {
    expect(baseUrl("https://api.example.com///")).toBe("https://api.example.com");
    expect(() => baseUrl("api.example.com")).toThrow("not an absolute URL");
    expect(() => baseUrl("file:///x")).toThrow("http or https");
  });

  it("reads Retry-After seconds only", () => {
    expect(retryAfter("5")).toBe(5);
    expect(retryAfter(" 7 ")).toBe(7);
    expect(retryAfter("-5")).toBeUndefined();
    expect(retryAfter("Fri, 31 Dec 2027 23:59:59 GMT")).toBeUndefined();
    expect(retryAfter(null)).toBeUndefined();
  });

  it("tells an API it cannot reach", async () => {
    const api = new Api({
      api: API,
      apiKey: SECRET,
      fetch: (async () => {
        throw new TypeError("fetch failed");
      }) as typeof fetch,
    });
    await expect(api.listSchemas(SITE)).rejects.toThrow(`Could not reach ${API}: fetch failed`);
  });

  it("tells an answer that is not problem details", async () => {
    const api = new Api({
      api: API,
      apiKey: SECRET,
      fetch: (async () => new Response("<html>", { status: 502, statusText: "Bad Gateway" })) as typeof fetch,
    });
    await expect(api.listSchemas(SITE)).rejects.toThrow("502: Bad Gateway");
  });
});
