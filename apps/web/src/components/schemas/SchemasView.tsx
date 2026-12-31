"use client";

import { useState, useTransition } from "react";
import Link from "next/link";
import { FileJson, Plus } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { schemaHref } from "@/components/schemas/links";
import { buttonVariants } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { setValidationMode } from "@/lib/data/schema-actions";
import type { SchemasOverview } from "@/lib/data/schemas";
import type { EnvironmentValidation } from "@/lib/data/types";
import { formatDateTime, formatNumber, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const MODES: EnvironmentValidation["validationMode"][] = ["off", "warn", "enforce"];
const head = "h-9 font-normal text-muted-foreground";

interface SchemasViewProps extends SchemasOverview {
  siteId: string;
  timezone: string;
  /** Whether the caller's role may change schemas and validation (`roleAccess().canManageSite`). */
  canManage: boolean;
}

/** The Event Schemas page: the site's schemas, the events it sent without one, and each environment's validation. */
export function SchemasView({ siteId, timezone, schemas, unschematized, environments, canManage }: SchemasViewProps) {
  return (
    <div className="flex flex-col gap-5">
      {!canManage && <p className="text-sm text-muted-foreground">{t("schemas.readOnly")}</p>}
      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel
          title={t("schemas.list")}
          action={
            canManage && (
              <Link
                href={schemaHref("/schemas/new", siteId)}
                className={cn(buttonVariants(), "h-9 gap-2 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700")}
              >
                <Plus className="size-4" aria-hidden />
                {t("schemas.new")}
              </Link>
            )
          }
        >
          {schemas.length === 0 ? (
            <EmptyState icon={FileJson} title={t("schemas.listEmpty.title")} description={t("schemas.listEmpty.text")} />
          ) : (
            <div className="overflow-x-auto rounded-lg border border-border">
              <Table>
                <TableHeader className="bg-muted/50">
                  <TableRow>
                    <TableHead className={`${head} pl-4`}>{t("schemas.col.event")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.version")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.properties")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.changed")}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {schemas.map((schema) => (
                    <TableRow key={schema.eventName}>
                      <TableCell className="py-3 pl-4">
                        <Link
                          href={schemaHref(`/schemas/${encodeURIComponent(schema.eventName)}`, siteId)}
                          className="font-mono text-xs text-violet-700 underline-offset-4 hover:underline"
                        >
                          {schema.eventName}
                        </Link>
                      </TableCell>
                      <TableCell className="py-3 tabular-nums">{schema.version}</TableCell>
                      <TableCell className="py-3 tabular-nums">{formatNumber(schema.properties.length)}</TableCell>
                      <TableCell className="py-3 text-muted-foreground tabular-nums">{formatDateTime(schema.createdAt, timezone)}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          )}
        </Panel>

        <Panel title={t("schemas.validation")}>
          <p className="mb-4 text-[13px] text-muted-foreground">{t("schemas.validationText")}</p>
          <div className="flex flex-col gap-3">
            {environments.map((environment) => (
              <ValidationMode key={environment.name} siteId={siteId} environment={environment} canManage={canManage} />
            ))}
          </div>
        </Panel>
      </section>

      <Panel title={t("schemas.unschematized")}>
        <p className="mb-3 text-[13px] text-muted-foreground">{t("schemas.unschematizedText")}</p>
        {unschematized.length === 0 ? (
          <p className="text-[13px]">{t("schemas.unschematizedEmpty")}</p>
        ) : (
          <div className="overflow-x-auto rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className={`${head} pl-4`}>{t("schemas.col.event")}</TableHead>
                  <TableHead className={head}>{t("schemas.col.properties")}</TableHead>
                  <TableHead className={head}>{t("schemas.col.lastSeen")}</TableHead>
                  <TableHead className={head}>
                    <span className="sr-only">{t("schemas.createFrom")}</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {unschematized.map((event) => (
                  <TableRow key={event.eventName}>
                    <TableCell className="py-3 pl-4 font-mono text-xs">{event.eventName}</TableCell>
                    <TableCell className="py-3 tabular-nums">{formatNumber(event.propertyCount)}</TableCell>
                    <TableCell className="py-3 text-muted-foreground tabular-nums">{formatDateTime(event.lastSeenAt, timezone)}</TableCell>
                    <TableCell className="py-2 text-right">
                      {canManage && (
                        <Link
                          href={schemaHref("/schemas/new", siteId, { event: event.eventName })}
                          className={cn(buttonVariants({ variant: "outline" }), "h-8 font-normal")}
                          aria-label={t("schemas.createFromLabel", { name: event.eventName })}
                        >
                          {t("schemas.createFrom")}
                        </Link>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        )}
      </Panel>
    </div>
  );
}

/** One environment's validation mode, changed as soon as another is picked. */
function ValidationMode({
  siteId,
  environment,
  canManage,
}: {
  siteId: string;
  environment: EnvironmentValidation;
  canManage: boolean;
}) {
  const [mode, setMode] = useState(environment.validationMode);
  const [message, setMessage] = useState<{ error: boolean; text: string } | null>(null);
  const [pending, startTransition] = useTransition();
  const saving = useIdempotencyKey();
  const label = t("schemas.modeLabel", { environment: environment.name });

  const change = (next: EnvironmentValidation["validationMode"]) => {
    const previous = mode;
    setMode(next);
    setMessage(null);
    const key = saving.keyFor({ siteId, environment: environment.name, next });
    startTransition(async () => {
      const result = await setValidationMode(siteId, environment.name, next, key);
      if (result.ok) {
        saving.reset();
        setMessage({ error: false, text: t("schemas.modeSaved", { environment: environment.name, mode: t(`schemas.mode.${next}` satisfies MessageKey) }) });
        return;
      }
      if (!result.keepKey) saving.reset();
      setMode(previous);
      setMessage({ error: true, text: t(result.error) });
    });
  };

  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-center justify-between gap-3">
        <span id={`mode-${environment.name}`} className="font-mono text-xs">
          {environment.name}
        </span>
        <Select value={mode} disabled={pending || !canManage} onValueChange={(value) => change((value ?? "off") as EnvironmentValidation["validationMode"])}>
          <SelectTrigger className="h-9 w-56" aria-label={label}>
            <SelectValue>{(value: EnvironmentValidation["validationMode"]) => t(`schemas.mode.${value}` satisfies MessageKey)}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            {MODES.map((value) => (
              <SelectItem key={value} value={value}>
                {t(`schemas.mode.${value}` satisfies MessageKey)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>
      <p role={message?.error ? "alert" : "status"} className={`text-xs empty:hidden ${message?.error ? "text-destructive" : "text-success"}`}>
        {message?.text ?? ""}
      </p>
    </div>
  );
}
