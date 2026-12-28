/**
 * Incident notes on the status page, newest first. Add one when a component is down or degraded for longer than a
 * few minutes, and update it until it is resolved (docs/operations.md, "Status page"). Times are UTC.
 */
export type Incident = {
  /** A stable id, such as the date and a short name. */
  id: string;
  title: string;
  /** When it started, as an ISO date-time in UTC. */
  startedAt: string;
  /** When it was resolved, or null while it lasts. */
  resolvedAt: string | null;
  components: ReadonlyArray<"ingest" | "api" | "dashboard">;
  /** What happened and what was done, in a few sentences. */
  notes: string;
};

export const INCIDENTS: readonly Incident[] = [];
