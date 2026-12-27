import type { TrackedEvent } from "./tracker.js";

/**
 * What the debug build reports (docs/ARCHITECTURE.md, T9): every request the tracker sends, ingest's answer with the
 * reason code of every rejected or warned event, network errors and retries. The regular build never calls it.
 */
export interface Debug {
  /** Events go out: with fetch, `attempt` counting retries from 0, or, when `attempt` is null, with sendBeacon. */
  sending(events: readonly TrackedEvent[], attempt: number | null): void;
  /** Ingest answered the fetch of `event`. */
  answered(event: TrackedEvent, response: Response): void;
  /** The fetch of `event` got no answer: a network error, an ad blocker or a cancelled request. */
  failed(event: TrackedEvent, error: unknown): void;
  /** `event` is sent again after `ms` milliseconds. */
  retrying(event: TrackedEvent, ms: number): void;
  /** `event` is not sent: the browser sends Do-Not-Track or Global Privacy Control (`signal`) to a site that honours them, or holds the opt-out flag (`IGNORE`). */
  ignored(event: TrackedEvent, signal: boolean): void;
}

/** An entry of `rejected` or `warnings` in ingest's answer (contracts/problem-details.schema.json, EventIssue). */
interface Issue {
  code?: string;
  pointer?: string;
  detail?: string;
}

/** The members of ingest's answer the debug output names: a 202 or problem details. */
interface Answer {
  code?: string;
  detail?: string;
  rejected?: Issue[];
  warnings?: Issue[];
}

const PREFIX = "Open Metrics:";

const describe = (issue: Issue) =>
  `${issue.code}${issue.pointer ? ` at ${issue.pointer}` : ""}${issue.detail ? `: ${issue.detail}` : ""}`;

/** The debug output on the browser console, each line starting with "Open Metrics:". */
export function consoleDebug(log: Pick<Console, "log" | "warn" | "error"> = console): Debug {
  return {
    ignored(event, signal) {
      const reason = signal
        ? "this browser sends Do-Not-Track or Global Privacy Control, which the site honours (data-dnt)"
        : "this browser is excluded (localStorage openmetrics_ignore)";
      log.log(`${PREFIX} "${event.name}" not sent: ${reason}`);
    },
    sending(events, attempt) {
      const names = events.map((event) => `"${event.name}"`).join(", ");
      if (attempt == null) log.log(`${PREFIX} sending ${names} with sendBeacon; its answer cannot be read`, events);
      else log.log(`${PREFIX} sending ${names}${attempt ? ` (retry ${attempt})` : ""}`, events);
    },
    answered(event, response) {
      const name = `"${event.name}"`;
      response
        .json()
        .catch(() => ({}))
        .then((body: Answer) => {
          const answer = body && typeof body == "object" ? body : {};
          const rejected = Array.isArray(answer.rejected) ? answer.rejected : [];
          const warnings = Array.isArray(answer.warnings) ? answer.warnings : [];
          for (const issue of rejected) log.error(`${PREFIX} ${name} rejected (${response.status}): ${describe(issue)}`);
          for (const issue of warnings) log.warn(`${PREFIX} ${name} accepted with a warning: ${describe(issue)}`);
          if (response.status == 202) {
            if (!rejected.length && !warnings.length) log.log(`${PREFIX} ${name} accepted (202)`);
          } else if (!rejected.length) {
            log.error(`${PREFIX} ${name} not accepted (${response.status}): ${describe({ code: answer.code ?? "no reason code", detail: answer.detail })}`);
          }
        });
    },
    failed(event, error) {
      log.warn(`${PREFIX} "${event.name}" got no answer: a network error, an ad blocker or a cancelled request`, error);
    },
    retrying(event, ms) {
      log.log(`${PREFIX} sending "${event.name}" again in ${ms / 1000} s`);
    },
  };
}
