"use server";

import { ApiError } from "@openmetrics/api-client";
import { unstable_rethrow } from "next/navigation";
import { auditQuery, type AuditFilter, type AuditPage } from "@/lib/data/audit-log";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server action of the audit log page: reads a filtered page of the organization's audit records with the user's
// session. It only reads, so it needs no Idempotency-Key.

export type AuditResult = { ok: true; page: AuditPage } | { ok: false; error: MessageKey };

/** A page of the organization's audit records that match the filter, after the cursor's page. */
export async function loadAuditRecords(organizationId: string, filter: AuditFilter, cursor?: string): Promise<AuditResult> {
  try {
    const page = await (await getDataSource()).listAuditRecords(organizationId, auditQuery(filter, cursor));
    return { ok: true, page };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.code === "forbidden") return { ok: false, error: "auditLog.forbidden" };
    if (error instanceof ApiError && error.code === "validation_failed") return { ok: false, error: "auditLog.invalid" };
    return { ok: false, error: "auditLog.loadFailed" };
  }
}

/** The first page of the organization's audit records, or `null` when it cannot be read. */
export async function firstAuditPage(organizationId: string): Promise<AuditPage | null> {
  const result = await loadAuditRecords(organizationId, {});
  return result.ok ? result.page : null;
}
