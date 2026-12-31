"use client";

import { useState, useTransition } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Pencil, Trash2 } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { schemaHref } from "@/components/schemas/links";
import { Button, buttonVariants } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { deleteSchema } from "@/lib/data/schema-actions";
import type { EventSchemaVersion } from "@/lib/data/types";
import { formatDateTime, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const head = "h-9 font-normal text-muted-foreground";

interface SchemaDetailProps {
  siteId: string;
  timezone: string;
  /** Every version, newest first. */
  versions: EventSchemaVersion[];
  /** The version shown. */
  version: number;
  /** Whether the caller's role may change and delete the schema (`roleAccess().canManageSite`). */
  canManage: boolean;
}

/**
 * One version of a schema with its properties, the list of versions, and editing and deleting the schema for the roles
 * that may.
 */
export function SchemaDetail({ siteId, timezone, versions, version, canManage }: SchemaDetailProps) {
  const shown = versions.find((v) => v.version === version) ?? versions[0];
  const latest = versions[0];
  const name = latest.eventName;
  const base = `/schemas/${encodeURIComponent(name)}`;

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center gap-3">
        <Link href={schemaHref("/schemas", siteId)} className="text-[13px] text-violet-700 underline-offset-4 hover:underline">
          ← {t("schemas.back")}
        </Link>
        {canManage && (
          <div className="ml-auto flex gap-2">
            <Link href={schemaHref(`${base}/edit`, siteId)} className={cn(buttonVariants({ variant: "outline" }), "h-9 gap-2 font-normal")}>
              <Pencil className="size-4" aria-hidden />
              {t("schemas.edit")}
            </Link>
            <DeleteSchema siteId={siteId} eventName={name} />
          </div>
        )}
      </div>
      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel
          title={t("schemas.versionOf", { version: shown.version, count: versions.length })}
          action={<span className="text-[13px] text-muted-foreground">{t("schemas.createdAt", { date: formatDateTime(shown.createdAt, timezone) })}</span>}
        >
          <p className="mb-4 text-[13px]">{shown.description ?? <span className="text-muted-foreground">{t("schemas.noDescription")}</span>}</p>
          {shown.properties.length === 0 ? (
            <p className="text-[13px] text-muted-foreground">{t("schemas.noProperties")}</p>
          ) : (
            <div className="overflow-x-auto rounded-lg border border-border">
              <Table>
                <TableHeader className="bg-muted/50">
                  <TableRow>
                    <TableHead className={`${head} pl-4`}>{t("schemas.col.path")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.type")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.required")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.allowed")}</TableHead>
                    <TableHead className={head}>{t("schemas.col.description")}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {shown.properties.map((property) => (
                    <TableRow key={property.path}>
                      <TableCell className="py-3 pl-4 font-mono text-xs">{property.path}</TableCell>
                      <TableCell className="py-3 font-mono text-xs">{property.type}</TableCell>
                      <TableCell className="py-3">{property.required ? t("explorerPage.yes") : t("explorerPage.no")}</TableCell>
                      <TableCell className="max-w-56 py-3 font-mono text-xs break-words whitespace-normal">
                        {property.allowedValues ? property.allowedValues.join(", ") : t("schemas.anyValue")}
                      </TableCell>
                      <TableCell className="max-w-56 py-3 break-words whitespace-normal">{property.description ?? t("explorerPage.none")}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          )}
        </Panel>
        <Panel title={t("schemas.versions")}>
          <ol className="flex flex-col gap-1">
            {versions.map((v) => (
              <li key={v.version}>
                <Link
                  href={schemaHref(base, siteId, v.version === latest.version ? {} : { version: String(v.version) })}
                  aria-current={v.version === shown.version ? "page" : undefined}
                  className={cn(
                    "flex items-center justify-between rounded-md px-3 py-2 text-[13px] hover:bg-muted",
                    v.version === shown.version && "bg-violet-50 text-violet-800",
                  )}
                >
                  <span>
                    {t("schemas.version", { version: v.version })}
                    {v.version === latest.version && <span className="ml-2 text-xs text-muted-foreground">({t("schemas.latest")})</span>}
                  </span>
                  <span className="text-muted-foreground tabular-nums">{formatDateTime(v.createdAt, timezone)}</span>
                </Link>
              </li>
            ))}
          </ol>
        </Panel>
      </section>
    </div>
  );
}

function DeleteSchema({ siteId, eventName }: { siteId: string; eventName: string }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const deleting = useIdempotencyKey();

  const confirm = () => {
    const key = deleting.keyFor({ siteId, eventName });
    startTransition(async () => {
      const result = await deleteSchema(siteId, eventName, key);
      if (result.ok) {
        deleting.reset();
        setOpen(false);
        router.push(schemaHref("/schemas", siteId));
        return;
      }
      if (!result.keepKey) deleting.reset();
      setError(result.error);
    });
  };

  return (
    <Dialog
      open={open}
      onOpenChange={(next: boolean) => {
        setError(null);
        setOpen(next);
      }}
    >
      <Button variant="outline" className="h-9 gap-2 font-normal text-destructive" onClick={() => setOpen(true)}>
        <Trash2 className="size-4" aria-hidden />
        {t("schemas.delete")}
      </Button>
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("schemas.deleteTitle", { name: eventName })}</DialogTitle>
          <DialogDescription>{t("schemas.deleteText", { name: eventName })}</DialogDescription>
        </DialogHeader>
        <p role="alert" className="text-[13px] text-destructive empty:hidden">
          {error ? t(error) : ""}
        </p>
        <DialogFooter>
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>{t("common.cancel")}</DialogClose>
          <Button
            variant="destructive"
            // The tinted destructive button misses 4.5:1 on the muted footer.
            className="h-9 bg-destructive font-normal text-white hover:bg-destructive/90"
            disabled={pending}
            onClick={confirm}
          >
            {t("schemas.delete")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
