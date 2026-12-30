import { format } from "node:util";

/**
 * The web server's log lines in Elastic Common Schema, as the backend writes them (docs/operations.md, "Logs"): one
 * JSON object per line with `@timestamp`, `log.level`, `log.logger`, `service.name`, `message` and, when an `Error`
 * is logged, `error.type`, `error.message` and `error.stack_trace`. Turned on with LOG_FORMAT=ecs
 * (src/instrumentation.ts); without it the server prints Next.js's plain text.
 *
 * Only the server's own process is changed, after Next.js has started it: the lines Next.js prints before
 * (its start banner) stay plain text.
 */

/** The service name in every line, as the backend's is openmetrics-backend. */
export const SERVICE_NAME = "openmetrics-web";

/** The version of Elastic Common Schema the lines follow; the backend's encoder writes the same. */
const ECS_VERSION = "8.11";

type Level = "DEBUG" | "INFO" | "WARN" | "ERROR";

/** The console methods that are replaced, with the level each logs at. */
const LEVELS = { debug: "DEBUG", log: "INFO", info: "INFO", warn: "WARN", error: "ERROR" } as const satisfies Record<
  string,
  Level
>;

type Method = keyof typeof LEVELS;

/** Marks a console whose methods are already replaced, so a second call (a dev server reload) changes nothing. */
const INSTALLED = Symbol.for("openmetrics.structured-logs");

/**
 * One log line: the arguments formatted as `console.log` formats them, except the first `Error`, which goes into the
 * `error` fields (its message is the line's message when nothing else is logged).
 */
export function ecsLine(level: Level, args: readonly unknown[], now: Date = new Date()): string {
  const error = args.find((arg): arg is Error => arg instanceof Error);
  const rest = error ? args.filter((arg) => arg !== error) : args;
  const message = rest.length > 0 ? format(...rest) : (error?.message ?? "");
  return JSON.stringify({
    "@timestamp": now.toISOString(),
    log: { level, logger: "web" },
    service: { name: SERVICE_NAME },
    message,
    ...(error ? { error: { type: error.name, message: error.message, stack_trace: error.stack ?? String(error) } } : {}),
    ecs: { version: ECS_VERSION },
  });
}

/** Where the lines go: standard output, and standard error for warnings and errors, as `console` writes them. */
export interface LogStreams {
  out: { write(line: string): unknown };
  err: { write(line: string): unknown };
}

/**
 * Replaces the console's `debug`, `log`, `info`, `warn` and `error` with ones that write {@link ecsLine}s. Calling it
 * again on the same console does nothing.
 */
export function installStructuredLogs(
  target: Pick<Console, Method> = console,
  streams: LogStreams = { out: process.stdout, err: process.stderr },
): void {
  const marked = target as Pick<Console, Method> & { [INSTALLED]?: true };
  if (marked[INSTALLED]) return;
  for (const [method, level] of Object.entries(LEVELS) as [Method, Level][]) {
    const stream = level === "WARN" || level === "ERROR" ? streams.err : streams.out;
    target[method] = (...args: unknown[]) => {
      stream.write(`${ecsLine(level, args)}\n`);
    };
  }
  marked[INSTALLED] = true;
}
