"use client";

import { useMemo, useState } from "react";
import { Activity, Funnel, MousePointerClick, Search, SearchX } from "lucide-react";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { CopyButton } from "@/components/common/CopyButton";
import { useEvents } from "@/components/common/EventsProvider";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuCheckboxItem,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
// TODO(P3-12, #119): events from the Event Explorer API and feed (Phase 3).
import type { TrackedEvent } from "@/lib/app-data";
import { formatDateTime, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const ALL = "__all__";
const HOUR = 3_600_000;
const ranges: { value: string; labelKey: MessageKey; ms: number }[] = [
  { value: "1h", labelKey: "explorerPage.range.1h", ms: HOUR },
  { value: "24h", labelKey: "explorerPage.range.24h", ms: 24 * HOUR },
  { value: "7d", labelKey: "explorerPage.range.7d", ms: 7 * 24 * HOUR },
  { value: "all", labelKey: "explorerPage.range.all", ms: Number.POSITIVE_INFINITY },
];

function payloadOf(e: TrackedEvent) {
  return JSON.stringify(
    {
      event: e.name,
      site_id: e.website,
      timestamp: e.time,
      url: e.properties.url ?? null,
      referrer: e.referrer || null,
      properties: e.properties,
    },
    null,
    2,
  );
}

function headersOf(e: TrackedEvent) {
  return JSON.stringify(
    {
      "Content-Type": "application/json",
      "User-Agent": e.userAgent,
      Referer: e.referrer || undefined,
      "X-Forwarded-For": `${e.ip} (anonymized)`,
    },
    null,
    2,
  );
}

const tabClass = "flex-none px-0 text-[13px] font-normal data-active:text-violet-600 after:bg-violet-600!";

export function ExplorerView() {
  const { events } = useEvents();
  const [query, setQuery] = useState("");
  const [name, setName] = useState<string>(ALL);
  const [range, setRange] = useState("24h");
  const [hidden, setHidden] = useState<Set<string>>(new Set());
  const [selectedId, setSelectedId] = useState<string | null>(events[0]?.id ?? null);

  const names = useMemo(() => Array.from(new Set(events.map((e) => e.name))).sort(), [events]);
  const websites = useMemo(() => Array.from(new Set(events.map((e) => e.website))).sort(), [events]);

  const rows = useMemo(() => {
    const newest = Math.max(...events.map((e) => Date.parse(e.time)));
    const windowMs = ranges.find((r) => r.value === range)?.ms ?? Number.POSITIVE_INFINITY;
    const q = query.trim().toLowerCase();
    return events.filter(
      (e) =>
        newest - Date.parse(e.time) <= windowMs &&
        (name === ALL || e.name === name) &&
        !hidden.has(e.website) &&
        (!q || `${e.name} ${e.website} ${JSON.stringify(e.properties)}`.toLowerCase().includes(q)),
    );
  }, [events, query, name, range, hidden]);

  const selected = rows.find((e) => e.id === selectedId) ?? rows[0] ?? null;

  return (
    <>
      <div className="flex flex-wrap gap-3">
        <div className="relative min-w-56 flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
          <Input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={t("eventsPage.search")}
            aria-label={t("eventsPage.search")}
            className="h-9 bg-card pl-9"
          />
        </div>
        <Select value={name} onValueChange={(v) => setName(v ?? ALL)}>
          <SelectTrigger className="h-9 w-40 bg-card" aria-label={t("eventsPage.allEvents")}>
            <SelectValue>{(v: string) => (v === ALL ? t("eventsPage.allEvents") : v)}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            <SelectItem value={ALL}>{t("eventsPage.allEvents")}</SelectItem>
            {names.map((n) => (
              <SelectItem key={n} value={n}>
                {n}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <Select value={range} onValueChange={(v) => setRange(v ?? "24h")}>
          <SelectTrigger className="h-9 w-40 bg-card" aria-label={t("explorerPage.range.24h")}>
            <SelectValue>{(v: string) => t(ranges.find((r) => r.value === v)?.labelKey ?? "explorerPage.range.24h")}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            {ranges.map((r) => (
              <SelectItem key={r.value} value={r.value}>
                {t(r.labelKey)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <DropdownMenu>
          <DropdownMenuTrigger render={<Button variant="outline" className="h-9 gap-2 bg-card px-3 font-normal" />}>
            <Funnel className="size-4 text-muted-foreground" aria-hidden />
            {t("explorerPage.filter")}
            {hidden.size > 0 && (
              <span className="rounded-full bg-violet-100 px-1.5 text-xs text-violet-700">{websites.length - hidden.size}</span>
            )}
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" className="w-56">
            <DropdownMenuGroup>
              <DropdownMenuLabel>{t("explorerPage.filterWebsites")}</DropdownMenuLabel>
              {websites.map((w) => (
                <DropdownMenuCheckboxItem
                  key={w}
                  checked={!hidden.has(w)}
                  onCheckedChange={(checked) =>
                    setHidden((prev) => {
                      const next = new Set(prev);
                      if (checked) next.delete(w);
                      else next.add(w);
                      return next;
                    })
                  }
                >
                  {w}
                </DropdownMenuCheckboxItem>
              ))}
            </DropdownMenuGroup>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>

      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel
          title={t("eventsPage.recent")}
          action={<span className="text-[13px] text-muted-foreground">{t("explorerPage.count", { count: rows.length })}</span>}
        >
          <div className="overflow-hidden rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className="h-9 pl-4 font-normal text-muted-foreground">{t("eventsPage.colTime")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("eventsPage.colName")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colWebsite")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("eventsPage.colProperties")}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((e) => {
                  const isSelected = selected?.id === e.id;
                  return (
                    <TableRow
                      key={e.id}
                      tabIndex={0}
                      aria-selected={isSelected}
                      onClick={() => setSelectedId(e.id)}
                      onKeyDown={(ev) => {
                        if (ev.key === "Enter" || ev.key === " ") {
                          ev.preventDefault();
                          setSelectedId(e.id);
                        }
                      }}
                      className={cn(
                        "cursor-pointer outline-none focus-visible:bg-muted/60",
                        isSelected && "bg-violet-50/70 hover:bg-violet-50",
                      )}
                    >
                      <TableCell className="py-3 pl-4 text-muted-foreground tabular-nums">{formatDateTime(e.time)}</TableCell>
                      <TableCell className="py-3">{e.name}</TableCell>
                      <TableCell className="py-3 text-foreground/80">{e.website}</TableCell>
                      <TableCell className="max-w-56 truncate py-3 font-mono text-xs text-foreground/75">
                        {JSON.stringify(e.properties)}
                      </TableCell>
                    </TableRow>
                  );
                })}
                {rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={4} className="p-0">
                      {events.length === 0 ? (
                        <EmptyState
                          icon={Activity}
                          title={t("empty.noEvents.title")}
                          description={t("empty.noEvents.text")}
                          action={<InstallTrackingLink />}
                        />
                      ) : (
                        <EmptyState icon={SearchX} title={t("empty.noMatches.title")} description={t("empty.noMatches.text")} />
                      )}
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </div>
        </Panel>

        <Panel title={t("explorerPage.details")}>
          {selected ? (
            <Tabs defaultValue="payload" className="gap-4">
              <TabsList variant="line" className="h-9 w-full justify-start gap-5 border-b border-border px-0">
                <TabsTrigger value="payload" className={tabClass}>{t("explorerPage.payload")}</TabsTrigger>
                <TabsTrigger value="headers" className={tabClass}>{t("explorerPage.headers")}</TabsTrigger>
              </TabsList>
              {(["payload", "headers"] as const).map((tab) => {
                const text = tab === "payload" ? payloadOf(selected) : headersOf(selected);
                return (
                  <TabsContent key={tab} value={tab} className="relative">
                    <pre
                      className="max-h-96 overflow-auto rounded-lg bg-muted/60 p-4 pb-12 font-mono text-[12px] leading-relaxed text-foreground/85"
                      aria-label={t(`explorerPage.${tab}`)}
                      tabIndex={0}
                    >
                      <code>{text}</code>
                    </pre>
                    <CopyButton text={text} className="absolute right-2.5 bottom-2.5" />
                  </TabsContent>
                );
              })}
            </Tabs>
          ) : (
            <EmptyState icon={MousePointerClick} title={t("explorerPage.selectHint")} />
          )}
        </Panel>
      </section>
    </>
  );
}
