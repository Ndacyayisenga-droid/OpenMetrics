"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Field, formatInstant, ListNote } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { selectClass } from "@/components/websites/fields";
import { loadAuditRecords } from "@/lib/data/audit-actions";
import type { AuditFilter, AuditPage } from "@/lib/data/audit-log";
import { messages, t, type MessageKey } from "@/lib/messages";

/** The groups of actions the page filters by: the part of an action before its first dot. */
export const AUDIT_GROUPS: { value: string; label: MessageKey }[] = [
  { value: "site", label: "auditLog.groupSite" },
  { value: "environment", label: "auditLog.groupEnvironment" },
  { value: "tracking_key", label: "auditLog.groupTrackingKey" },
  { value: "api_key", label: "auditLog.groupApiKey" },
  { value: "export", label: "auditLog.groupExport" },
  { value: "export_schedule", label: "auditLog.groupExportSchedule" },
  { value: "import", label: "auditLog.groupImport" },
  { value: "deletion_request", label: "auditLog.groupDeletion" },
  { value: "event_schema", label: "auditLog.groupEventSchema" },
  { value: "goal", label: "auditLog.groupGoal" },
  { value: "alert_rule", label: "auditLog.groupAlertRule" },
  { value: "funnel", label: "auditLog.groupFunnel" },
  { value: "segment", label: "auditLog.groupSegment" },
  { value: "report", label: "auditLog.groupReport" },
  { value: "report_schedule", label: "auditLog.groupReportSchedule" },
  { value: "shared_link", label: "auditLog.groupSharedLink" },
  { value: "annotation", label: "auditLog.groupAnnotation" },
  { value: "member", label: "auditLog.groupMember" },
  { value: "organization", label: "auditLog.groupOrganization" },
  { value: "support_access", label: "auditLog.groupSupportAccess" },
  { value: "suspension", label: "auditLog.groupSuspension" },
];

/** An action in words, for example "Changed the retention period"; the action itself when it is not known. */
export function actionLabel(action: string): string {
  const key = `auditAction.${action}`;
  return key in messages ? t(key as MessageKey) : action;
}

/** Who took an action, in words. */
export function actorLabel(actor: Schemas["AuditActor"]): string {
  if (actor.type === "system") return t("auditLog.actorSystem");
  if (actor.type === "staff") return t("auditLog.actorStaff");
  return actor.name ?? t("auditLog.actorDeleted");
}

/**
 * The organization's audit log (docs/ARCHITECTURE.md P9): who did what to which resource, and when, newest first,
 * filtered by a group of actions and a range of UTC dates, a page at a time. Owners and admins only.
 */
export function AuditLogSettings({
  organizationId,
  initial,
  canRead,
}: {
  organizationId: string | undefined;
  initial: AuditPage | null;
  canRead: boolean;
}) {
  if (!canRead || !organizationId) {
    return <p className="text-sm text-muted-foreground">{t("auditLog.forbidden")}</p>;
  }
  return <AuditLog organizationId={organizationId} initial={initial} />;
}

function AuditLog({ organizationId, initial }: { organizationId: string; initial: AuditPage | null }) {
  const [draft, setDraft] = useState<AuditFilter>({});
  const [filter, setFilter] = useState<AuditFilter>({});
  const [records, setRecords] = useState<Schemas["AuditRecord"][] | null>(initial?.data ?? null);
  const [cursor, setCursor] = useState<string | null>(initial?.next_cursor ?? null);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const reversed = !!draft.from && !!draft.to && draft.from > draft.to;

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || reversed) return;
    const next = { ...draft };
    setError(null);
    startTransition(async () => {
      const result = await loadAuditRecords(organizationId, next);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      setFilter(next);
      setRecords(result.page.data);
      setCursor(result.page.next_cursor);
    });
  }

  function more() {
    if (pending || !cursor) return;
    setError(null);
    startTransition(async () => {
      const result = await loadAuditRecords(organizationId, filter, cursor);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      setRecords((current) => [...(current ?? []), ...result.page.data]);
      setCursor(result.page.next_cursor);
    });
  }

  return (
    <Panel title={t("auditLog.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">{t("auditLog.text")}</p>
        <form onSubmit={apply} aria-label={t("auditLog.filterLabel")} className="flex flex-col gap-3">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <Field id="audit-group" label={t("auditLog.group")}>
              <select
                id="audit-group"
                value={draft.group ?? ""}
                onChange={(e) => setDraft({ ...draft, group: e.target.value || undefined })}
                className={selectClass}
              >
                <option value="">{t("auditLog.groupAll")}</option>
                {AUDIT_GROUPS.map((group) => (
                  <option key={group.value} value={group.value}>
                    {t(group.label)}
                  </option>
                ))}
              </select>
            </Field>
            <Field id="audit-from" label={t("auditLog.from")}>
              <Input
                id="audit-from"
                type="date"
                value={draft.from ?? ""}
                onChange={(e) => setDraft({ ...draft, from: e.target.value || undefined })}
              />
            </Field>
            <Field id="audit-to" label={t("auditLog.to")}>
              <Input
                id="audit-to"
                type="date"
                value={draft.to ?? ""}
                aria-invalid={reversed || undefined}
                aria-describedby={reversed ? "audit-to-error" : undefined}
                onChange={(e) => setDraft({ ...draft, to: e.target.value || undefined })}
              />
              {reversed && (
                <p id="audit-to-error" className="text-destructive">
                  {t("dataSettings.reversed")}
                </p>
              )}
            </Field>
          </div>
          <div>
            <Button type="submit" variant="outline" className="h-9 font-normal" disabled={pending || reversed}>
              {t("auditLog.apply")}
            </Button>
          </div>
        </form>
        {error && (
          <p className="text-destructive" role="alert">
            {t(error)}
          </p>
        )}
        <AuditTable records={records} />
        {cursor && (
          <div>
            <Button variant="outline" className="h-9 font-normal" disabled={pending} onClick={more}>
              {pending ? t("auditLog.loading") : t("auditLog.more")}
            </Button>
          </div>
        )}
        <p role="status" className="sr-only">
          {records ? t("auditLog.shown", { count: records.length }) : ""}
        </p>
      </div>
    </Panel>
  );
}

function AuditTable({ records }: { records: Schemas["AuditRecord"][] | null }) {
  if (records === null) return <ListNote>{t("auditLog.loadFailed")}</ListNote>;
  if (records.length === 0) return <ListNote>{t("auditLog.empty")}</ListNote>;
  return (
    <div className="overflow-x-auto">
      <Table>
        <caption className="sr-only">{t("auditLog.caption")}</caption>
        <TableHeader>
          <TableRow>
            <TableHead>{t("auditLog.colTime")}</TableHead>
            <TableHead>{t("auditLog.colActor")}</TableHead>
            <TableHead>{t("auditLog.colAction")}</TableHead>
            <TableHead>{t("auditLog.colTarget")}</TableHead>
            <TableHead>{t("auditLog.colDetails")}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {records.map((record) => (
            <TableRow key={record.id}>
              <TableCell className="whitespace-nowrap">{formatInstant(record.occurred_at)}</TableCell>
              <TableCell className="whitespace-normal">{actorLabel(record.actor)}</TableCell>
              <TableCell className="whitespace-normal">
                <span className="block">{actionLabel(record.action)}</span>
                <span className="block font-mono text-xs text-muted-foreground">{record.action}</span>
              </TableCell>
              <TableCell className="whitespace-normal">
                <span className="block">{record.target.type}</span>
                {record.target.id && (
                  <span className="block font-mono text-xs text-muted-foreground" title={record.target.id}>
                    {record.target.id.slice(0, 8)}
                  </span>
                )}
              </TableCell>
              <TableCell className="whitespace-normal">
                {Object.keys(record.details).length > 0 && (
                  <dl className="grid grid-cols-[auto_1fr] gap-x-2 text-xs">
                    {Object.entries(record.details).map(([key, value]) => (
                      <div key={key} className="contents">
                        <dt className="text-muted-foreground">{key}</dt>
                        <dd className="font-mono break-all">{value}</dd>
                      </div>
                    ))}
                  </dl>
                )}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
