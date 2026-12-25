import Link from "next/link";
import { CircleCheck, CopyX, Database, OctagonX, ShieldCheck, TriangleAlert } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricCard } from "@/components/common/MetricCard";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { receivedOf, shareOf } from "@/lib/data/quality";
import type { DataQuality } from "@/lib/data/types";
import { formatLongDate, formatNumber, formatPercent, t } from "@/lib/messages";
import { QUALITY_DAYS, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

const head = "h-9 font-normal text-muted-foreground";
const num = "text-right tabular-nums";

interface QualityViewProps {
  siteId: string;
  /** The environment; production when null. */
  environment: string | null;
  days: number;
  quality: DataQuality;
}

/** `/quality` with the site, environment and a range kept. */
function qualityHref(siteId: string, environment: string | null, days: string): string {
  const href = withSite("/quality", siteId, environment);
  return days === "7" ? href : `${href}${href.includes("?") ? "&" : "?"}days=${days}`;
}

/** The Event Explorer for one event name of the environment. */
function explorerHref(siteId: string, environment: string | null, eventName: string): string {
  const href = withSite("/explorer", siteId, environment);
  return `${href}${href.includes("?") ? "&" : "?"}event=${encodeURIComponent(eventName)}`;
}

/** A count with its share of the received events, for example "37 (0.2%)". */
function Count({ value, received }: { value: number; received: number }) {
  if (value === 0) return <span className="text-muted-foreground">0</span>;
  return (
    <>
      {formatNumber(value)} <span className="text-muted-foreground">({formatPercent(shareOf(value, received))})</span>
    </>
  );
}

/** The data-quality view: rejected, warned and duplicate events per event name, reason code and metered day. */
export function QualityView({ siteId, environment, days, quality }: QualityViewProps) {
  const { totals } = quality;
  const received = receivedOf(totals);
  const share = (value: number) => t("quality.ofReceived", { share: formatPercent(shareOf(value, received)) });
  const range = t("quality.range", { from: formatLongDate(quality.from), to: formatLongDate(quality.to) });
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <nav aria-label={t("quality.rangeLabel")} className="flex gap-1 rounded-lg border border-border p-1">
          {QUALITY_DAYS.map((value) => (
            <Button
              key={value}
              variant="ghost"
              className={cn("h-8 px-3 font-normal", String(days) === value && "bg-muted")}
              aria-current={String(days) === value ? "page" : undefined}
              render={<Link href={qualityHref(siteId, environment, value)} />}
            >
              {t(`quality.days.${value}`)}
            </Button>
          ))}
        </nav>
        <p className="text-[13px] text-muted-foreground">{range}</p>
      </div>

      <section aria-label={t("quality.totals")} className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4">
        <MetricCard icon={Database} iconClassName="bg-violet-100 text-violet-700 dark:bg-violet-950 dark:text-violet-300" label={t("quality.stored")} value={formatNumber(totals.stored)} footer={t("quality.received", { count: formatNumber(received) })} />
        <MetricCard icon={TriangleAlert} iconClassName="bg-amber-100 text-amber-800 dark:bg-amber-950 dark:text-amber-300" label={t("quality.warned")} value={formatNumber(totals.warned)} footer={share(totals.warned)} />
        <MetricCard icon={OctagonX} iconClassName="bg-red-100 text-red-700 dark:bg-red-950 dark:text-red-300" label={t("quality.rejected")} value={formatNumber(totals.rejected)} footer={share(totals.rejected)} />
        <MetricCard icon={CopyX} iconClassName="bg-sky-100 text-sky-700 dark:bg-sky-950 dark:text-sky-300" label={t("quality.duplicates")} value={formatNumber(totals.duplicates)} footer={share(totals.duplicates)} />
      </section>

      <Panel title={t("quality.byEvent")}>
        {quality.events.length === 0 ? (
          <EmptyState icon={ShieldCheck} title={t("quality.empty.title")} description={t("quality.empty.text")} />
        ) : (
          <div className="overflow-x-auto rounded-lg border border-border">
            <Table>
              <TableHeader className="bg-muted/50">
                <TableRow>
                  <TableHead className={`${head} pl-4`}>{t("quality.col.event")}</TableHead>
                  <TableHead className={`${head} text-right`}>{t("quality.stored")}</TableHead>
                  <TableHead className={`${head} text-right`}>{t("quality.warned")}</TableHead>
                  <TableHead className={`${head} text-right`}>{t("quality.rejected")}</TableHead>
                  <TableHead className={`${head} pr-4 text-right`}>{t("quality.duplicates")}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {quality.events.map((event) => {
                  const eventReceived = receivedOf(event);
                  return (
                    <TableRow key={event.eventName ?? ""}>
                      <TableCell className="pl-4 font-mono text-xs">
                        {event.eventName === null ? (
                          <span className="font-sans text-muted-foreground">{t("quality.noName")}</span>
                        ) : (
                          <Link href={explorerHref(siteId, environment, event.eventName)} className="hover:underline">
                            {event.eventName}
                          </Link>
                        )}
                      </TableCell>
                      <TableCell className={num}>{formatNumber(event.stored)}</TableCell>
                      <TableCell className={num}><Count value={event.warned} received={eventReceived} /></TableCell>
                      <TableCell className={num}><Count value={event.rejected} received={eventReceived} /></TableCell>
                      <TableCell className={`${num} pr-4`}><Count value={event.duplicates} received={eventReceived} /></TableCell>
                    </TableRow>
                  );
                })}
              </TableBody>
            </Table>
          </div>
        )}
      </Panel>

      <section className="grid gap-5 xl:grid-cols-2">
        <Panel title={t("quality.byCode")}>
          {quality.codes.length === 0 ? (
            <EmptyState icon={CircleCheck} title={t("quality.noCodes.title")} description={t("quality.noCodes.text")} />
          ) : (
            <div className="overflow-x-auto rounded-lg border border-border">
              <Table>
                <TableHeader className="bg-muted/50">
                  <TableRow>
                    <TableHead className={`${head} pl-4`}>{t("quality.col.code")}</TableHead>
                    <TableHead className={head}>{t("quality.col.outcome")}</TableHead>
                    <TableHead className={`${head} pr-4 text-right`}>{t("quality.col.count")}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {quality.codes.map((code) => (
                    <TableRow key={`${code.outcome}/${code.code}`}>
                      <TableCell className="pl-4 font-mono text-xs">{code.code}</TableCell>
                      <TableCell>{t(code.outcome === "rejected" ? "quality.rejected" : "quality.warned")}</TableCell>
                      <TableCell className={`${num} pr-4`}>{formatNumber(code.count)}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          )}
        </Panel>

        <Panel title={t("quality.ledger")}>
          <p className="mb-3 text-[13px] text-muted-foreground">{t("quality.ledgerNote")}</p>
          {quality.days.length === 0 ? (
            <p className="text-sm text-muted-foreground">{t("quality.noDays")}</p>
          ) : (
            <div className="overflow-x-auto rounded-lg border border-border">
              <Table>
                <TableHeader className="bg-muted/50">
                  <TableRow>
                    <TableHead className={`${head} pl-4`}>{t("quality.col.day")}</TableHead>
                    <TableHead className={`${head} text-right`}>{t("quality.col.billable")}</TableHead>
                    <TableHead className={`${head} text-right`}>{t("quality.duplicates")}</TableHead>
                    <TableHead className={`${head} pr-4 text-right`}>{t("quality.rejected")}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {quality.days.map((day) => {
                    const dayReceived = day.billable + day.duplicates + day.rejected;
                    return (
                      <TableRow key={day.day}>
                        <TableCell className="pl-4">{formatLongDate(day.day)}</TableCell>
                        <TableCell className={num}>{formatNumber(day.billable)}</TableCell>
                        <TableCell className={num}><Count value={day.duplicates} received={dayReceived} /></TableCell>
                        <TableCell className={`${num} pr-4`}><Count value={day.rejected} received={dayReceived} /></TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </div>
          )}
        </Panel>
      </section>
    </div>
  );
}
