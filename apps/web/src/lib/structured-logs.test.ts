import { describe, expect, it } from "vitest";
import { ecsLine, installStructuredLogs, SERVICE_NAME } from "./structured-logs";

const NOW = new Date("2026-12-30T10:00:00.000Z");

describe("ecsLine", () => {
  it("writes one JSON object with the backend's fields", () => {
    const line = ecsLine("INFO", ["Session check refused: HTTP %d", 401], NOW);

    expect(line).not.toContain("\n");
    expect(JSON.parse(line)).toEqual({
      "@timestamp": "2026-12-30T10:00:00.000Z",
      log: { level: "INFO", logger: "web" },
      service: { name: SERVICE_NAME },
      message: "Session check refused: HTTP 401",
      ecs: { version: "8.11" },
    });
  });

  it("puts a logged error into the error fields, and its message into the line's when nothing else is logged", () => {
    const failure = new TypeError("fetch failed");

    const withText = JSON.parse(ecsLine("ERROR", ["Loading the stream failed:", failure], NOW));
    const alone = JSON.parse(ecsLine("ERROR", [failure], NOW));

    expect(withText.message).toBe("Loading the stream failed:");
    expect(withText.error).toMatchObject({ type: "TypeError", message: "fetch failed" });
    expect(withText.error.stack_trace).toContain("TypeError: fetch failed");
    expect(alone.message).toBe("fetch failed");
  });

  it("keeps a multi-line message on one line", () => {
    const line = ecsLine("WARN", ["first\nsecond"], NOW);

    expect(line.split("\n")).toHaveLength(1);
    expect(JSON.parse(line).message).toBe("first\nsecond");
  });
});

describe("installStructuredLogs", () => {
  const consoleLike = (): Pick<Console, "debug" | "log" | "info" | "warn" | "error"> => ({
    debug: () => {},
    log: () => {},
    info: () => {},
    warn: () => {},
    error: () => {},
  });

  function streams() {
    const out: string[] = [];
    const err: string[] = [];
    return { out, err, streams: { out: { write: (line: string) => out.push(line) }, err: { write: (line: string) => err.push(line) } } };
  }

  it("writes info lines to standard output and warnings and errors to standard error", () => {
    const target = consoleLike();
    const written = streams();

    installStructuredLogs(target, written.streams);
    target.log("ready");
    target.debug("details");
    target.warn("slow");
    target.error(new Error("broken"));

    expect(written.out.map((line) => JSON.parse(line).log.level)).toEqual(["INFO", "DEBUG"]);
    expect(written.err.map((line) => JSON.parse(line).log.level)).toEqual(["WARN", "ERROR"]);
    expect([...written.out, ...written.err].every((line) => line.endsWith("}\n"))).toBe(true);
  });

  it("does nothing the second time", () => {
    const target = consoleLike();
    const first = streams();
    const second = streams();

    installStructuredLogs(target, first.streams);
    installStructuredLogs(target, second.streams);
    target.info("once");

    expect(first.out).toHaveLength(1);
    expect(second.out).toHaveLength(0);
  });
});
