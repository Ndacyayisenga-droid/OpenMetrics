import type { Schemas } from "@openmetrics/api-client";
import { shiftDate } from "@/lib/data/dates";
import type { AuditQuery } from "@/lib/data/source";

/** How many records a page of the audit log page shows. */
export const AUDIT_PAGE_SIZE = 50;

/** The filters of the audit log page: a group of actions, and a range of UTC dates. */
export interface AuditFilter {
  /** The part of the actions before their first dot, for example `export`; all actions without it. */
  group?: string;
  /** The first UTC date, `yyyy-mm-dd`. */
  from?: string;
  /** The last UTC date, `yyyy-mm-dd`. */
  to?: string;
}

/** The API query of a filter and a page: whole UTC days, `to` included. */
export function auditQuery(filter: AuditFilter, cursor?: string): AuditQuery {
  return {
    limit: AUDIT_PAGE_SIZE,
    ...(filter.group ? { action: filter.group } : {}),
    ...(filter.from ? { from: `${filter.from}T00:00:00Z` } : {}),
    ...(filter.to ? { to: `${shiftDate(filter.to, 1)}T00:00:00Z` } : {}),
    ...(cursor ? { cursor } : {}),
  };
}

export type AuditPage = Schemas["AuditRecordPage"];
