"use client";

import { useMemo, useState } from "react";
import { Activity, Search, SearchX } from "lucide-react";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { useEvents } from "@/components/common/EventsProvider";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatDateTime, t } from "@/lib/messages";

const ALL = "__all__";
const MAX_ROWS = 6;

/** Compact recent-events table with search; the full tool lives on /explorer. */
export function EventExplorer() {
  const { events } = useEvents();
  const eventNames = useMemo(() => Array.from(new Set(events.map((e) => e.name))).sort(), [events]);
  const [query, setQuery] = useState("");
  const [name, setName] = useState<string>(ALL);

  const rows = useMemo(() => {
    const q = query.trim().toLowerCase();
    return events
      .filter(
        (e) =>
          (name === ALL || e.name === name) &&
          (!q || e.name.includes(q) || JSON.stringify(e.properties).toLowerCase().includes(q)),
      )
      .slice(0, MAX_ROWS);
  }, [events, query, name]);

  return (
    <Panel
      title={t("eventsPage.recent")}
      action={<ViewAllLink href="/explorer" label={t("nav.explorer")} />}
      contentClassName="flex flex-col gap-4"
    >
      {events.length === 0 ? (
        <EmptyState
          icon={Activity}
          title={t("empty.noEvents.title")}
          description={t("empty.noEvents.text")}
          action={<InstallTrackingLink />}
        />
      ) : (
        <>
          <div className="flex flex-wrap gap-3">
            <div className="relative min-w-48 flex-1">
              <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
              <Input
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder={t("eventsPage.search")}
                aria-label={t("eventsPage.search")}
                className="h-9 pl-9"
              />
            </div>
            <Select value={name} onValueChange={(v) => setName(v ?? ALL)}>
              <SelectTrigger className="h-9 w-44" aria-label={t("eventsPage.allEvents")}>
                <SelectValue>{(v: string) => (v === ALL ? t("eventsPage.allEvents") : v)}</SelectValue>
              </SelectTrigger>
              <SelectContent>
                <SelectItem value={ALL}>{t("eventsPage.allEvents")}</SelectItem>
                {eventNames.map((n) => (
                  <SelectItem key={n} value={n}>
                    {n}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>

          <div className="overflow-hidden rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className="h-9 pl-4 font-normal text-muted-foreground">{t("eventsPage.colTime")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("eventsPage.colName")}</TableHead>
                  <TableHead className="h-9 font-normal text-muted-foreground">{t("eventsPage.colProperties")}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((e) => (
                  <TableRow key={e.id}>
                    <TableCell className="py-3 pl-4 text-muted-foreground tabular-nums">{formatDateTime(e.time)}</TableCell>
                    <TableCell className="py-3">{e.name}</TableCell>
                    <TableCell className="py-3 font-mono text-xs text-foreground/75">{JSON.stringify(e.properties)}</TableCell>
                  </TableRow>
                ))}
                {rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={3} className="p-0">
                      <EmptyState icon={SearchX} title={t("empty.noMatches.title")} description={t("empty.noMatches.text")} />
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </div>
        </>
      )}
    </Panel>
  );
}
