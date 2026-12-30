"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Activity, Pause, Play, Search, SearchX } from "lucide-react";
import { useQueryState } from "nuqs";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { EventDetails } from "@/components/explorer/EventDetails";
import { ExplorerFilterBar } from "@/components/explorer/ExplorerFilterBar";
import { useExplorerStream, type StreamStatus } from "@/components/explorer/useExplorerStream";
import { usePageTransition } from "@/components/layout/PageTransition";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { loadExplorerEvents } from "@/lib/data/explorer-actions";
import type { ExplorerEvent, ExplorerEventPage } from "@/lib/data/types";
import { NO_FILTERS, type ExplorerFilters } from "@/lib/explorer-filters";
import { formatDateTime, t } from "@/lib/messages";
import { explorerEventParser } from "@/lib/search-params";
import { cn } from "@/lib/utils";

/**
 * The most events the list keeps. Beyond it the oldest are dropped, and with them the way to load older ones, so a
 * page left open on a busy site does not grow without end.
 */
export const MAX_EVENTS = 1000;

const ALL = "__all__";

/** Newest first by receive time, each event once. */
export function mergeEvents(newer: ExplorerEvent[], older: ExplorerEvent[]): ExplorerEvent[] {
  const seen = new Set<string>();
  return [...newer, ...older]
    .filter((event) => !seen.has(event.id) && seen.add(event.id))
    .sort((a, b) => b.receivedAt.localeCompare(a.receivedAt) || b.id.localeCompare(a.id));
}

const statusStyle: Record<StreamStatus | "paused", string> = {
  connecting: "bg-muted-foreground",
  live: "bg-success animate-pulse",
  paused: "bg-amber-500",
  offline: "bg-destructive",
};

interface ExplorerEventsProps {
  siteId: string;
  environment: string | null;
  eventName: string | null;
  /** The other filters of the list and stream, and the list's window. */
  filters?: ExplorerFilters;
  timezone: string;
  initial: ExplorerEventPage;
}

/** The events of the environment that match the filters: the stored ones of the window, and new ones as they arrive. */
export function ExplorerEvents({ siteId, environment, eventName, filters = NO_FILTERS, timezone, initial }: ExplorerEventsProps) {
  const [events, setEvents] = useState(initial.events);
  const [cursor, setCursor] = useState(initial.nextCursor);
  const [paused, setPaused] = useState(false);
  const [waiting, setWaiting] = useState<ExplorerEvent[]>([]);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [query, setQuery] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(initial.events[0]?.id ?? null);
  const [, setEventName] = useQueryState("event", explorerEventParser);
  const startTransition = usePageTransition();
  const pausedRef = useRef(paused);
  useEffect(() => {
    pausedRef.current = paused;
  }, [paused]);

  const add = useCallback((newer: ExplorerEvent[]) => {
    setEvents((current) => {
      const merged = mergeEvents(newer, current);
      if (merged.length <= MAX_EVENTS) return merged;
      setCursor(null);
      return merged.slice(0, MAX_EVENTS);
    });
  }, []);

  const status = useExplorerStream({
    siteId,
    environment,
    eventName,
    filters,
    onEvent: (event) => {
      if (pausedRef.current) setWaiting((current) => mergeEvents([event], current));
      else add([event]);
    },
    // Events that arrived while the stream was interrupted are in the newest page.
    onReconnect: () => {
      void loadExplorerEvents(siteId, environment, eventName, filters, null).then((page) => {
        if (!page) return;
        if (pausedRef.current) setWaiting((current) => mergeEvents(page.events, current));
        else add(page.events);
      });
    },
  });

  const resume = () => {
    add(waiting);
    setWaiting([]);
    setPaused(false);
  };

  const loadOlder = async () => {
    if (!cursor) return;
    setLoading(true);
    const page = await loadExplorerEvents(siteId, environment, eventName, filters, cursor);
    setLoading(false);
    setFailed(!page);
    if (!page) return;
    setEvents((current) => mergeEvents(current, page.events));
    setCursor(page.nextCursor);
  };

  const names = useMemo(
    () => Array.from(new Set([...(eventName ? [eventName] : []), ...events.map((event) => event.name)])).sort(),
    [events, eventName],
  );

  const rows = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return events;
    return events.filter((event) =>
      `${event.name} ${event.page.hostname}${event.page.path} ${JSON.stringify(event.properties)}`.toLowerCase().includes(q),
    );
  }, [events, query]);

  const selected = rows.find((event) => event.id === selectedId) ?? rows[0] ?? null;
  const shown: StreamStatus | "paused" = paused ? "paused" : status;

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center gap-3">
        <div className="relative min-w-56 flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
          <Input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={t("explorerPage.search")}
            aria-label={t("explorerPage.search")}
            className="h-9 bg-card pl-9"
          />
        </div>
        <Select
          value={eventName ?? ALL}
          onValueChange={(value) => void setEventName(!value || value === ALL ? null : value, { startTransition })}
        >
          <SelectTrigger className="h-9 w-44 bg-card" aria-label={t("explorerPage.eventName")}>
            <SelectValue>{(value: string) => (value === ALL ? t("eventsPage.allEvents") : value)}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            <SelectItem value={ALL}>{t("eventsPage.allEvents")}</SelectItem>
            {names.map((name) => (
              <SelectItem key={name} value={name}>
                {name}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <p role="status" className="flex items-center gap-2 text-[13px] text-muted-foreground">
          <span className={cn("size-2 rounded-full", statusStyle[shown])} aria-hidden />
          {t(`explorerPage.status.${shown}`)}
        </p>
        <Button
          variant="outline"
          className="h-9 gap-2 bg-card px-3 font-normal"
          onClick={() => (paused ? resume() : setPaused(true))}
        >
          {paused ? <Play className="size-4" aria-hidden /> : <Pause className="size-4" aria-hidden />}
          {paused
            ? waiting.length > 0
              ? t("explorerPage.resumeWithNew", { count: waiting.length })
              : t("explorerPage.resume")
            : t("explorerPage.pause")}
        </Button>
      </div>

      <ExplorerFilterBar filters={filters} />

      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel
          title={t("explorerPage.tabEvents")}
          action={<span className="text-[13px] text-muted-foreground">{t("explorerPage.count", { count: rows.length })}</span>}
        >
          <p className="mb-3 text-[13px] text-muted-foreground">{t(`explorerPage.window.${filters.window}`)}</p>
          <div className="overflow-x-auto rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className="h-9 pl-4 font-normal text-muted-foreground">{t("explorerPage.colTime")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colEvent")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colPage")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colLocation")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colDevice")}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((event) => {
                  const isSelected = selected?.id === event.id;
                  return (
                    <TableRow
                      key={event.id}
                      tabIndex={0}
                      aria-selected={isSelected}
                      onClick={() => setSelectedId(event.id)}
                      onKeyDown={(ev) => {
                        if (ev.key === "Enter" || ev.key === " ") {
                          ev.preventDefault();
                          setSelectedId(event.id);
                        }
                      }}
                      className={cn(
                        "cursor-pointer outline-none focus-visible:bg-muted/60 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ring focus-visible:outline-solid",
                        isSelected && "bg-violet-50/70 hover:bg-violet-50",
                      )}
                    >
                      <TableCell className="py-3 pl-4 text-muted-foreground tabular-nums">
                        {formatDateTime(event.receivedAt, timezone)}
                      </TableCell>
                      <TableCell className="py-3 font-mono text-xs">{event.name}</TableCell>
                      <TableCell className="max-w-48 truncate py-3 text-foreground/80">{event.page.path || t("explorerPage.none")}</TableCell>
                      <TableCell className="py-3 text-foreground/80">
                        {[event.city, event.country].filter(Boolean).join(", ") || t("explorerPage.none")}
                      </TableCell>
                      <TableCell className="py-3 text-foreground/80">
                        {[event.deviceType, event.browser].filter(Boolean).join(" · ") || t("explorerPage.none")}
                      </TableCell>
                    </TableRow>
                  );
                })}
                {rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={5} className="p-0">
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
          {failed && (
            <p role="alert" className="mt-3 text-[13px] text-destructive">
              {t("explorerPage.loadFailed")}
            </p>
          )}
          {cursor && (
            <Button variant="outline" className="mt-3" disabled={loading} onClick={() => void loadOlder()}>
              {t("explorerPage.loadOlder")}
            </Button>
          )}
        </Panel>

        <Panel title={t("explorerPage.details")}>
          <EventDetails event={selected} timezone={timezone} siteId={siteId} />
        </Panel>
      </section>
    </div>
  );
}
