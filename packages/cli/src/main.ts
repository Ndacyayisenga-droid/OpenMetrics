import { writeFileSync } from "node:fs";
import { parseArgs } from "node:util";
import { Api, ApiError } from "./api.js";
import {
  checkProtocol,
  MAX_BATCH_SIZE,
  readEvents,
  uuidv7,
  type Issue,
  type Json,
  type TrackingEvent,
} from "./events.js";
import { checkSchemas, type EventSchema, type SchemaSource, type ValidationMode } from "./schemas.js";
import { generateTypes } from "./types.js";

/** Where the CLI reads its settings and writes its output; process.env and the standard streams by default. */
export interface Io {
  env: { [name: string]: string | undefined };
  out: (text: string) => void;
  err: (text: string) => void;
  fetch?: typeof fetch;
  sleep?: (ms: number) => Promise<void>;
  now?: () => number;
  version?: string;
}

/** Exit codes: everything passed, a check failed or events were rejected, or the command could not run. */
export const EXIT_OK = 0;
export const EXIT_FAILED = 1;
export const EXIT_ERROR = 2;

const HELP = `Usage: openmetrics <command> [options]

Commands:
  validate <file...>      Check events against the tracking protocol and, with --site, the site's event schemas.
  send <file...>          Send events from files (or - for standard input) to the tracking endpoint.
  send --name <event>     Send one event, with -p key=value for each property.
  pull-types --site <id>  Write TypeScript types of the site's event schemas.

Files hold a tracking request ({"events": [...]}), an array of events, or one event. Events without event_id get one.

Options:
  --site <id>             The site whose event schemas to use (validate, pull-types).
  --mode <mode>           enforce (default) or warn: how validate treats events without a schema and broken schemas.
  --out <file>            Write the types to a file instead of standard output (pull-types).
  --name <event>          The name of the event to send.
  -p, --property <k=v>    A property of the event to send; values are read as JSON if they parse, else as text.
                          Dotted keys nest: -p cart.total=49.9
  --url <url>             The url of the event to send (required for pageview).
  --schema-version <n>    The schema version of the event to send.
  --tracking-key <key>    The site's tracking key (send); or OPENMETRICS_TRACKING_KEY.
  --api <url>             The API's base URL; or OPENMETRICS_API.
  --dry-run               Check the events and print the request body instead of sending it (send).
  --json                  Print the result as JSON.
  -h, --help              Show this help.
  -v, --version           Show the version.

Environment:
  OPENMETRICS_API_KEY       A secret API key (om_sk_...): schemas:read for validate --site and pull-types,
                            events:write for send. Never given as an option, so it stays out of shell history.
  OPENMETRICS_TRACKING_KEY  The site's tracking key, for send.
  OPENMETRICS_API           The API's base URL: the address of your Open Metrics installation.

Exit codes: 0 passed, 1 events are invalid or were rejected, 2 the command could not run.
`;

class UsageError extends Error {}

function required(value: string | undefined, message: string): string {
  if (!value) throw new UsageError(message);
  return value;
}

function api(values: { api?: string | undefined }, io: Io): Api {
  const apiKey = required(io.env.OPENMETRICS_API_KEY, "Set OPENMETRICS_API_KEY to a secret API key (om_sk_...).");
  if (!apiKey.startsWith("om_sk_")) throw new UsageError("OPENMETRICS_API_KEY must be a secret API key (om_sk_...).");
  const base = required(values.api ?? io.env.OPENMETRICS_API, "Give the API's base URL with --api or OPENMETRICS_API.");
  return new Api({
    api: base,
    apiKey,
    ...(io.fetch ? { fetch: io.fetch } : {}),
    ...(io.sleep ? { sleep: io.sleep } : {}),
  });
}

function format(file: string, issue: Issue, events: TrackingEvent[]): string {
  const name = events[issue.index]?.name;
  return `${file}: event ${issue.index}${typeof name == "string" ? ` (${name})` : ""}: ${issue.severity} ${issue.code} at ${issue.pointer}: ${issue.detail}`;
}

/** A schema source that asks the API once per name and version. */
function cachedSource(client: Api, site: string): SchemaSource {
  const cache = new Map<string, Promise<EventSchema | undefined>>();
  return (eventName, version) => {
    const key = `${eventName}\u0000${version ?? ""}`;
    let found = cache.get(key);
    if (!found) cache.set(key, (found = client.schema(site, eventName, version)));
    return found;
  };
}

async function validate(files: string[], values: Values, io: Io): Promise<number> {
  if (files.length == 0) throw new UsageError("Name the files to validate.");
  const mode = (values.mode ?? "enforce") as ValidationMode;
  if (mode != "enforce" && mode != "warn") throw new UsageError("--mode is enforce or warn.");
  const source = values.site ? cachedSource(api(values, io), values.site) : undefined;
  const results: { file: string; events: number; issues: Issue[] }[] = [];
  for (const file of files) {
    let events: TrackingEvent[];
    try {
      events = readEvents(file);
    } catch (error) {
      throw new UsageError(`${file}: ${(error as Error).message}`);
    }
    const issues = checkProtocol(events);
    const rejected = new Set(issues.filter((issue) => issue.severity == "error").map((issue) => issue.index));
    if (source) {
      const checked = events.map((event, index) => (rejected.has(index) ? { name: "pageview" } : event));
      issues.push(...(await checkSchemas(checked, mode, source)));
    }
    issues.sort((a, b) => a.index - b.index);
    results.push({ file, events: events.length, issues });
    if (!values.json) for (const issue of issues) io.out(format(file, issue, events));
  }
  const errors = results.reduce(
    (sum, result) => sum + result.issues.filter((issue) => issue.severity == "error").length,
    0,
  );
  const warnings = results.reduce((sum, result) => sum + result.issues.length, 0) - errors;
  const total = results.reduce((sum, result) => sum + result.events, 0);
  if (values.json) {
    io.out(JSON.stringify({ valid: errors == 0, schemas: Boolean(source), mode, files: results }, null, 2));
  } else {
    const against = source
      ? `the tracking protocol and the event schemas of site ${values.site} (${mode})`
      : "the tracking protocol";
    io.out(
      `${total} event${total == 1 ? "" : "s"} checked against ${against}: ${errors} error${errors == 1 ? "" : "s"}, ${warnings} warning${warnings == 1 ? "" : "s"}.`,
    );
    if (!source) io.out("Give --site to check the events against the site's event schemas too.");
  }
  return errors == 0 ? EXIT_OK : EXIT_FAILED;
}

/** Reads a property value of -p: JSON if it parses, else the text. */
export function propertyValue(text: string): Json {
  try {
    return JSON.parse(text) as Json;
  } catch {
    return text;
  }
}

/** The properties of -p key=value options; dotted keys nest. */
export function properties(options: string[]): { [key: string]: Json } {
  const result: { [key: string]: Json } = {};
  for (const option of options) {
    const equals = option.indexOf("=");
    if (equals <= 0) throw new UsageError(`-p ${option} is not key=value.`);
    const path = option.slice(0, equals).split(".");
    // Names of the object machinery are never property names (the protocol allows letters, digits and _ only, which
    // __proto__ matches), and assigning them would change Object.prototype.
    for (const segment of path) {
      if (segment == "__proto__" || segment == "constructor" || segment == "prototype") {
        throw new UsageError(`-p ${option} uses the name ${segment}, which is not allowed.`);
      }
    }
    let object = result;
    for (const segment of path.slice(0, -1)) {
      const next = Object.hasOwn(object, segment) ? object[segment] : undefined;
      if (next === undefined) object = object[segment] = {};
      else if (typeof next == "object" && next !== null && !Array.isArray(next)) object = next;
      else throw new UsageError(`-p ${option} nests below a property that has a value.`);
    }
    object[path[path.length - 1]!] = propertyValue(option.slice(equals + 1));
  }
  return result;
}

async function send(files: string[], values: Values, io: Io): Promise<number> {
  const now = io.now ?? Date.now;
  let events: TrackingEvent[];
  let labels: string[];
  if (values.name !== undefined) {
    if (files.length > 0) throw new UsageError("Give either files or --name, not both.");
    const event: TrackingEvent = { event_id: uuidv7(now()), name: values.name };
    if (values.url !== undefined) event.url = values.url;
    if (values["schema-version"] !== undefined) {
      const version = Number(values["schema-version"]);
      if (!Number.isInteger(version)) throw new UsageError("--schema-version is a whole number.");
      event.schema_version = version;
    }
    if (values.property?.length) event.properties = properties(values.property);
    events = [event];
    labels = ["--name"];
  } else {
    if (files.length == 0) throw new UsageError("Name the files to send, or give --name.");
    if (values.property?.length || values.url !== undefined || values["schema-version"] !== undefined) {
      throw new UsageError("-p, --url and --schema-version go with --name.");
    }
    events = [];
    labels = [];
    for (const file of files) {
      try {
        const read = readEvents(file);
        events.push(...read);
        labels.push(...read.map(() => file));
      } catch (error) {
        throw new UsageError(`${file}: ${(error as Error).message}`);
      }
    }
  }
  const timestamp = new Date(now()).toISOString();
  events = events.map((event) => (event.timestamp === undefined ? { ...event, timestamp } : event));
  const invalid = checkProtocol(events).filter((issue) => issue.severity == "error");
  if (invalid.length > 0) {
    for (const issue of invalid) io.err(format(labels[issue.index] ?? "", issue, events));
    io.err(
      `Nothing was sent: ${invalid.length} event${invalid.length == 1 ? " does" : "s do"} not match the tracking protocol.`,
    );
    return EXIT_FAILED;
  }
  if (values["dry-run"]) {
    for (let start = 0; start < events.length; start += MAX_BATCH_SIZE) {
      io.out(
        JSON.stringify({ events: events.slice(start, start + MAX_BATCH_SIZE) }, null, values.json ? undefined : 2),
      );
    }
    return EXIT_OK;
  }
  const trackingKey = required(
    values["tracking-key"] ?? io.env.OPENMETRICS_TRACKING_KEY,
    "Give the site's tracking key with --tracking-key or OPENMETRICS_TRACKING_KEY.",
  );
  const client = api(values, io);
  let accepted = 0;
  const rejected: Issue[] = [];
  const warnings: Issue[] = [];
  for (let start = 0; start < events.length; start += MAX_BATCH_SIZE) {
    const batch = events.slice(start, start + MAX_BATCH_SIZE);
    const result = await client.send(trackingKey, batch);
    const shift = (issue: Issue) => ({
      ...issue,
      index: issue.index + start,
      pointer: issue.pointer.replace(/^\/events\/\d+/, `/events/${issue.index + start}`),
    });
    accepted += result.accepted;
    rejected.push(...result.rejected.map(shift));
    warnings.push(...result.warnings.map(shift));
  }
  if (values.json) {
    io.out(JSON.stringify({ accepted, rejected, warnings, event_ids: events.map((event) => event.event_id) }, null, 2));
  } else {
    for (const issue of [...rejected, ...warnings].sort((a, b) => a.index - b.index)) {
      io.out(format(labels[issue.index] ?? "", issue, events));
    }
    io.out(
      `${accepted} of ${events.length} event${events.length == 1 ? "" : "s"} accepted, ${rejected.length} rejected, ${warnings.length} warning${warnings.length == 1 ? "" : "s"}.`,
    );
  }
  return rejected.length == 0 ? EXIT_OK : EXIT_FAILED;
}

async function pullTypes(positionals: string[], values: Values, io: Io): Promise<number> {
  if (positionals.length > 0) throw new UsageError("pull-types takes no files; give --out to write one.");
  const site = required(values.site, "Give the site with --site.");
  const schemas = await api(values, io).listSchemas(site);
  const source = generateTypes(schemas, site);
  if (values.out) {
    writeFileSync(values.out, source);
    io.out(
      values.json
        ? JSON.stringify({ out: values.out, events: schemas.length })
        : `Wrote the types of ${schemas.length} event schema${schemas.length == 1 ? "" : "s"} to ${values.out}.`,
    );
  } else {
    io.out(source.trimEnd());
  }
  return EXIT_OK;
}

const OPTIONS = {
  site: { type: "string" },
  mode: { type: "string" },
  out: { type: "string" },
  name: { type: "string" },
  property: { type: "string", short: "p", multiple: true },
  url: { type: "string" },
  "schema-version": { type: "string" },
  "tracking-key": { type: "string" },
  api: { type: "string" },
  "dry-run": { type: "boolean" },
  json: { type: "boolean" },
  help: { type: "boolean", short: "h" },
  version: { type: "boolean", short: "v" },
} as const;

type Values = {
  site?: string;
  mode?: string;
  out?: string;
  name?: string;
  property?: string[];
  url?: string;
  "schema-version"?: string;
  "tracking-key"?: string;
  api?: string;
  "dry-run"?: boolean;
  json?: boolean;
  help?: boolean;
  version?: boolean;
};

/** Runs the CLI with its arguments (without node and the script) and returns the exit code. */
export async function main(argv: string[], io: Io): Promise<number> {
  try {
    let parsed;
    try {
      parsed = parseArgs({ args: argv, options: OPTIONS, allowPositionals: true, strict: true });
    } catch (error) {
      throw new UsageError((error as Error).message);
    }
    const values = parsed.values as Values;
    const [command, ...rest] = parsed.positionals;
    if (values.version) {
      io.out(io.version ?? "unknown");
      return EXIT_OK;
    }
    if (values.help || command === undefined) {
      io.out(HELP.trimEnd());
      return command === undefined && !values.help ? EXIT_ERROR : EXIT_OK;
    }
    switch (command) {
      case "validate":
        return await validate(rest, values, io);
      case "send":
        return await send(rest, values, io);
      case "pull-types":
        return await pullTypes(rest, values, io);
      default:
        throw new UsageError(`Unknown command ${command}. Run openmetrics --help.`);
    }
  } catch (error) {
    if (error instanceof UsageError) {
      io.err(`openmetrics: ${error.message}`);
    } else if (error instanceof ApiError) {
      io.err(`openmetrics: the API answered ${error.message}`);
    } else {
      io.err(`openmetrics: ${(error as Error).message}`);
    }
    return EXIT_ERROR;
  }
}
