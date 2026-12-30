"use client";

import { useEffect, useRef, useState } from "react";
import { MousePointerClick, ShieldCheck } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { Code } from "@/components/explorer/EventDetails";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { loadRejectedEvents } from "@/lib/data/explorer-actions";
import type { RejectedEvent, RejectedEventPage } from "@/lib/data/types";
import { formatDateTime, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const ALL = "all";

/** How often the newest rejected and warned events are read again while the browser tab is visible. */
export const REJECTED_REFRESH_MS = 10_000;

/** Newest first by receive time, each entry once. */
export function mergeRejected(newer: RejectedEvent[], older: RejectedEvent[]): RejectedEvent[] {
  const seen = new Set<string>();
  return [...newer, ...older]
    .filter((entry) => !seen.has(entry.id) && seen.add(entry.id))
    .sort((a, b) => b.receivedAt.localeCompare(a.receivedAt) || b.id.localeCompare(a.id));
}
type Outcome = RejectedEvent["outcome"] | typeof ALL;
const outcomes: Outcome[] = [ALL, "rejected", "warned"];

const outcomeStyle: Record<RejectedEvent["outcome"], string> = {
  rejected: "bg-red-100 text-red-800",
  warned: "bg-amber-100 text-amber-900",
};

interface RejectedEventsProps {
  siteId: string;
  environment: string | null;
  timezone: string;
  initial: RejectedEventPage;
}

/**
 * The events ingest rejected or stored with a warning (`listDiagnostics`), with the reason for each. Diagnostics are
 * not streamed like events, so the newest page is read again every {@link REJECTED_REFRESH_MS} while the browser tab
 * is visible, and new entries appear at the top.
 */
export function RejectedEvents({ siteId, environment, timezone, initial }: RejectedEventsProps) {
  const [outcome, setOutcome] = useState<Outcome>(ALL);
  const outcomeRef = useRef(outcome);
  useEffect(() => {
    outcomeRef.current = outcome;
  }, [outcome]);
  const [entries, setEntries] = useState(initial.events);
  const [cursor, setCursor] = useState(initial.nextCursor);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(initial.events[0]?.id ?? null);

  const load = async (next: Outcome, after: string | null) => {
    setLoading(true);
    const page = await loadRejectedEvents(siteId, environment, next === ALL ? null : next, after);
    setLoading(false);
    setFailed(!page);
    if (!page) return;
    setEntries((current) => (after ? [...current, ...page.events.filter((e) => !current.some((c) => c.id === e.id))] : page.events));
    setCursor(page.nextCursor);
  };

  useEffect(() => {
    let stopped = false;
    const refresh = async () => {
      if (document.hidden) return;
      const asked = outcomeRef.current;
      const page = await loadRejectedEvents(siteId, environment, asked === ALL ? null : asked, null);
      // An answer for an outcome no longer shown is dropped; the outcome's own load replaced the list.
      if (stopped || !page || asked !== outcomeRef.current) return;
      setEntries((current) => mergeRejected(page.events, current));
    };
    const timer = setInterval(refresh, REJECTED_REFRESH_MS);
    document.addEventListener("visibilitychange", refresh);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [siteId, environment]);

  const selected = entries.find((entry) => entry.id === selectedId) ?? entries[0] ?? null;

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center gap-3">
        <p className="min-w-56 flex-1 text-[13px] text-muted-foreground">{t("explorerPage.rejectedIntro")}</p>
        <Select
          value={outcome}
          onValueChange={(value) => {
            const next = (value ?? ALL) as Outcome;
            setOutcome(next);
            void load(next, null);
          }}
        >
          <SelectTrigger className="h-9 w-52 bg-card" aria-label={t("explorerPage.outcome")}>
            <SelectValue>{(value: Outcome) => t(`explorerPage.outcome.${value}`)}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            {outcomes.map((value) => (
              <SelectItem key={value} value={value}>
                {t(`explorerPage.outcome.${value}`)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>

      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel
          title={t("explorerPage.tabRejected")}
          action={<span className="text-[13px] text-muted-foreground">{t("explorerPage.count", { count: entries.length })}</span>}
        >
          <div className="overflow-x-auto rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className="h-9 pl-4 font-normal text-muted-foreground">{t("explorerPage.colTime")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colOutcome")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colEvent")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colCode")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("explorerPage.colField")}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {entries.map((entry) => {
                  const isSelected = selected?.id === entry.id;
                  return (
                    <TableRow
                      key={entry.id}
                      tabIndex={0}
                      aria-selected={isSelected}
                      onClick={() => setSelectedId(entry.id)}
                      onKeyDown={(ev) => {
                        if (ev.key === "Enter" || ev.key === " ") {
                          ev.preventDefault();
                          setSelectedId(entry.id);
                        }
                      }}
                      className={cn(
                        "cursor-pointer outline-none focus-visible:bg-muted/60 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ring focus-visible:outline-solid",
                        isSelected && "bg-violet-50/70 hover:bg-violet-50",
                      )}
                    >
                      <TableCell className="py-3 pl-4 text-muted-foreground tabular-nums">
                        {formatDateTime(entry.receivedAt, timezone)}
                      </TableCell>
                      <TableCell className="py-3">
                        <Badge className={cn("font-normal", outcomeStyle[entry.outcome])}>
                          {t(`explorerPage.outcome.${entry.outcome}`)}
                        </Badge>
                      </TableCell>
                      <TableCell className="py-3 font-mono text-xs">{entry.eventName ?? t("explorerPage.unnamed")}</TableCell>
                      <TableCell className="py-3 font-mono text-xs">{entry.code}</TableCell>
                      <TableCell className="max-w-48 truncate py-3 font-mono text-xs text-foreground/75">
                        {entry.pointer ?? t("explorerPage.none")}
                      </TableCell>
                    </TableRow>
                  );
                })}
                {entries.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={5} className="p-0">
                      <EmptyState
                        icon={ShieldCheck}
                        title={t("explorerPage.noRejected.title")}
                        description={t("explorerPage.noRejected.text")}
                      />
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
            <Button variant="outline" className="mt-3" disabled={loading} onClick={() => void load(outcome, cursor)}>
              {t("explorerPage.loadMore")}
            </Button>
          )}
        </Panel>

        <Panel title={t("explorerPage.rejectedDetails")}>
          {selected ? (
            <div className="flex flex-col gap-4 text-[13px]">
              <dl className="grid grid-cols-[minmax(0,1fr)_minmax(0,2fr)] gap-x-4 gap-y-2">
                <dt className="text-muted-foreground">{t("explorerPage.colCode")}</dt>
                <dd className="font-mono break-words">{selected.code}</dd>
                <dt className="text-muted-foreground">{t("explorerPage.colField")}</dt>
                <dd className="font-mono break-words">{selected.pointer ?? t("explorerPage.none")}</dd>
              </dl>
              {selected.detail && <p>{selected.detail}</p>}
              <div className="flex flex-col gap-2">
                <h3 className="font-medium">{t("explorerPage.payloadAsSent")}</h3>
                <p className="text-muted-foreground">{t("explorerPage.payloadNote")}</p>
                <Code text={prettyPayload(selected.payload)} label={t("explorerPage.payloadAsSent")} />
              </div>
            </div>
          ) : (
            <EmptyState icon={MousePointerClick} title={t("explorerPage.selectRejectedHint")} />
          )}
        </Panel>
      </section>
    </div>
  );
}

/** The payload indented when it is valid JSON; as stored when it was cut. */
export function prettyPayload(payload: string): string {
  try {
    return JSON.stringify(JSON.parse(payload), null, 2);
  } catch {
    return payload;
  }
}
