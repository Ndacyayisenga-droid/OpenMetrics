import Link from "next/link";
import { MousePointerClick } from "lucide-react";
import { CopyButton } from "@/components/common/CopyButton";
import { EmptyState } from "@/components/common/EmptyState";
import { schemaHref } from "@/components/schemas/links";
import { Badge } from "@/components/ui/badge";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { ExplorerEvent } from "@/lib/data/types";
import { formatDateTime, formatMoney, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

export const tabClass = "flex-none px-0 text-[13px] font-normal data-active:text-violet-600 after:bg-violet-600!";

const validationStyle: Record<ExplorerEvent["validationStatus"], string> = {
  unvalidated: "bg-muted text-muted-foreground",
  valid: "bg-emerald-100 text-emerald-800",
  warned: "bg-amber-100 text-amber-900",
};

/** A value or a dash, for enrichment that has none (empty strings in the API). */
const orNone = (...parts: string[]) => parts.filter(Boolean).join(" ") || t("explorerPage.none");

const url = (part: { hostname: string; path: string }) => orNone(`${part.hostname}${part.path}`);

/** The rows of the enrichment tab: what the server derived from the request, never the IP address or user agent. */
function enrichment(event: ExplorerEvent, timezone: string): [MessageKey, string][] {
  const utm = Object.entries(event.utm)
    .filter(([, value]) => value)
    .map(([key, value]) => `${key}=${value}`)
    .join(", ");
  return [
    ["explorerPage.field.timestamp", formatDateTime(event.timestamp, timezone)],
    ["explorerPage.field.received", formatDateTime(event.receivedAt, timezone)],
    ["explorerPage.field.environment", event.environment],
    ["explorerPage.field.page", url(event.page)],
    ["explorerPage.field.referrer", url(event.referrer)],
    ["explorerPage.field.channel", orNone(event.channel)],
    ["explorerPage.field.utm", orNone(utm)],
    ["explorerPage.field.location", orNone([event.city, event.region, event.country].filter(Boolean).join(", "))],
    ["explorerPage.field.browser", orNone(event.browser, event.browserVersion)],
    ["explorerPage.field.os", orNone(event.os, event.osVersion)],
    ["explorerPage.field.device", orNone(event.deviceType)],
    ["explorerPage.field.bot", event.isBot ? t("explorerPage.yes") : t("explorerPage.no")],
    ["explorerPage.field.revenue", event.revenue ? formatMoney(event.revenue.amount, event.revenue.currency) : t("explorerPage.none")],
  ];
}

function Code({ text, label }: { text: string; label: string }) {
  return (
    <div className="relative">
      <pre
        className="max-h-96 overflow-auto rounded-lg bg-muted/60 p-4 pb-12 font-mono text-[12px] leading-relaxed text-foreground/85"
        aria-label={label}
        tabIndex={0}
      >
        <code>{text}</code>
      </pre>
      <CopyButton text={text} className="absolute right-2.5 bottom-2.5" />
    </div>
  );
}

/** The selected event: its validation with a link to its schema version, properties, enrichment and the whole event as JSON. */
export function EventDetails({ event, timezone, siteId }: { event: ExplorerEvent | null; timezone: string; siteId: string }) {
  if (!event) return <EmptyState icon={MousePointerClick} title={t("explorerPage.selectHint")} />;
  const properties = Object.entries(event.properties);
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono text-sm">{event.name}</span>
        <Badge className={cn("font-normal", validationStyle[event.validationStatus])}>
          {t(`explorerPage.validation.${event.validationStatus}`)}
        </Badge>
        {event.schemaVersion !== null ? (
          <Link
            href={schemaHref(`/schemas/${encodeURIComponent(event.name)}`, siteId, { version: String(event.schemaVersion) })}
            className="text-[13px] text-violet-700 underline-offset-4 hover:underline"
          >
            {t("explorerPage.schemaVersion", { version: event.schemaVersion })}
          </Link>
        ) : (
          <span className="text-[13px] text-muted-foreground">{t("explorerPage.noSchema")}</span>
        )}
      </div>
      <Tabs defaultValue="properties" className="gap-4">
        <TabsList variant="line" className="h-9 w-full justify-start gap-5 border-b border-border px-0">
          <TabsTrigger value="properties" className={tabClass}>{t("explorerPage.properties")}</TabsTrigger>
          <TabsTrigger value="enrichment" className={tabClass}>{t("explorerPage.enrichment")}</TabsTrigger>
          <TabsTrigger value="json" className={tabClass}>{t("explorerPage.json")}</TabsTrigger>
        </TabsList>
        <TabsContent value="properties">
          {properties.length === 0 ? (
            <p className="text-[13px] text-muted-foreground">{t("explorerPage.noProperties")}</p>
          ) : (
            <dl className="grid grid-cols-[minmax(0,1fr)_minmax(0,1.5fr)] gap-x-4 gap-y-2 text-[13px]">
              {properties.map(([key, value]) => (
                <div key={key} className="contents">
                  <dt className="font-mono break-words text-muted-foreground">{key}</dt>
                  <dd className="font-mono break-words">{JSON.stringify(value)}</dd>
                </div>
              ))}
            </dl>
          )}
        </TabsContent>
        <TabsContent value="enrichment">
          <dl className="grid grid-cols-[minmax(0,1fr)_minmax(0,1.5fr)] gap-x-4 gap-y-2 text-[13px]">
            {enrichment(event, timezone).map(([key, value]) => (
              <div key={key} className="contents">
                <dt className="text-muted-foreground">{t(key)}</dt>
                <dd className="break-words">{value}</dd>
              </div>
            ))}
          </dl>
        </TabsContent>
        <TabsContent value="json">
          <Code text={JSON.stringify(event, null, 2)} label={t("explorerPage.json")} />
        </TabsContent>
      </Tabs>
    </div>
  );
}

/** A payload or other text in a copyable code block. */
export { Code };
