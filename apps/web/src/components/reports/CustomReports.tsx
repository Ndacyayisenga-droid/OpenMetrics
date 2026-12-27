"use client";

import { useEffect, useId, useMemo, useRef, useState, useTransition, type FormEvent } from "react";
import { useRouter } from "next/navigation";
import type { Schemas } from "@openmetrics/api-client";
import { Copy, FileChartColumn, Plus, Trash2, X } from "lucide-react";
import { Bar, BarChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { CopyButton } from "@/components/common/CopyButton";
import { EmptyState } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { niceTicks, TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import { Button } from "@/components/ui/button";
import { ChartContainer, type ChartConfig } from "@/components/ui/chart";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { deleteReport, previewReport, saveReport } from "@/lib/data/report-actions";
import {
  dimensionLabelKeys,
  FILTER_DIMENSIONS,
  FILTER_OPERATORS,
  MAX_FILTER_VALUE_LENGTH,
  MAX_FILTERS,
  operatorLabelKeys,
  type FilterDimension,
  type FilterOperator,
} from "@/lib/filters";
import { t, type MessageKey } from "@/lib/messages";
import {
  ALLOWED,
  chartLabelKeys,
  draftProblem,
  formatMetric,
  MAX_LIMIT,
  MAX_REPORT_NAME_LENGTH,
  metricLabelKeys,
  NEW_DRAFT,
  presetLabelKeys,
  REPORT_PRESETS,
  REPORT_TYPES,
  resultTable,
  toDefinition,
  toDraft,
  toggleMetric,
  typeLabelKeys,
  withType,
  type ReportDraft,
  type ReportPreset,
  type ReportResults,
  type ResultTable,
} from "@/lib/reports";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

const selectClass =
  "h-8 w-full rounded-lg border border-input bg-transparent px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50";
const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";
const COLORS = ["#7c3aed", "#0ea5e9", "#f59e0b", "#10b981", "#f43f5e"];
/** How long the builder waits after a change before it updates the preview. */
const PREVIEW_DELAY_MS = 400;

type Preview =
  | { state: "loading" }
  | { state: "ready"; results: ReportResults; chart: Schemas["ReportChart"]; metrics: Schemas["AggregateMetric"][] }
  | { state: "failed"; error: MessageKey };

type Status = { kind: "success" | "error"; message: string } | null;

/**
 * Reports → Custom: the site's saved reports and a builder for new ones. Every change to the definition updates the
 * preview, whose numbers come from the same queries as the other reports; a report can be saved, renamed, duplicated
 * and deleted.
 */
export function CustomReports({
  siteId,
  reports,
  initialReportId,
}: {
  siteId?: string;
  reports: readonly Schemas["Report"][];
  /** The report opened first, such as the link in a report email names; a new report when it does not exist. */
  initialReportId?: string;
}) {
  const router = useRouter();
  const id = useId();
  const [initial] = useState(() => reports.find((report) => report.id === initialReportId) ?? null);
  const [openId, setOpenId] = useState<string | null>(initial?.id ?? null);
  const [draft, setDraft] = useState<ReportDraft>(() => (initial ? toDraft(initial.definition) : NEW_DRAFT));
  const [name, setName] = useState(initial?.name ?? "");
  const [nameInvalid, setNameInvalid] = useState(false);
  const [status, setStatus] = useState<Status>(null);
  const [preview, setPreview] = useState<{ key: string; value: Preview } | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [pending, startTransition] = useTransition();
  const saveKey = useIdempotencyKey();
  const deleteKey = useIdempotencyKey();
  const latest = useRef(0);

  const open = reports.find((report) => report.id === openId) ?? null;
  const problem = draftProblem(draft);
  const definition = useMemo(() => toDefinition(draft), [draft]);
  const definitionKey = JSON.stringify(definition);

  useEffect(() => {
    if (!siteId || problem) return;
    const request = ++latest.current;
    const timer = setTimeout(async () => {
      const result = await previewReport(siteId, definition);
      if (request !== latest.current) return;
      setPreview({
        key: definitionKey,
        value: result.ok
          ? { state: "ready", results: result.results, chart: definition.chart, metrics: definition.metrics }
          : { state: "failed", error: result.error },
      });
    }, PREVIEW_DELAY_MS);
    return () => clearTimeout(timer);
    // The definition is compared by its JSON, so an equal one does not ask again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [siteId, definitionKey, problem]);
  /** The preview of the current definition; loading until its answer arrives. */
  const shown: Preview = preview?.key === definitionKey ? preview.value : { state: "loading" };

  const update = (next: ReportDraft) => {
    setDraft(next);
    setStatus(null);
  };

  const openReport = (report: Schemas["Report"]) => {
    setOpenId(report.id);
    setDraft(toDraft(report.definition));
    setName(report.name);
    setNameInvalid(false);
    setStatus(null);
  };

  const startNew = () => {
    setOpenId(null);
    setDraft(NEW_DRAFT);
    setName("");
    setNameInvalid(false);
    setStatus(null);
  };

  const save = (asNew: boolean) => {
    if (!siteId) return;
    const reportName = asNew && open ? copyName(name) : name.trim();
    if (!reportName) {
      setNameInvalid(true);
      setStatus({ kind: "error", message: t("customReports.nameRequired") });
      return;
    }
    if (problem) {
      setStatus({ kind: "error", message: t(problem) });
      return;
    }
    const target = asNew || !open?.editable ? null : open.id;
    const input = { target, reportName, definition };
    startTransition(async () => {
      const result = await saveReport(siteId, target, reportName, definition, saveKey.keyFor(input));
      if (!result.ok) {
        if (!result.keepKey) saveKey.reset();
        setNameInvalid(Boolean(result.nameField));
        setStatus({ kind: "error", message: t(result.error) });
        return;
      }
      saveKey.reset();
      setNameInvalid(false);
      if (result.report) {
        setOpenId(result.report.id);
        setName(result.report.name);
      }
      setStatus({
        kind: "success",
        message: t(asNew ? "customReports.duplicated" : target ? "customReports.updated" : "customReports.savedMessage", {
          name: reportName,
        }),
      });
      router.refresh();
    });
  };

  const remove = () => {
    if (!siteId || !open) return;
    const report = open;
    startTransition(async () => {
      const result = await deleteReport(siteId, report.id, deleteKey.keyFor(report.id));
      setConfirmDelete(false);
      if (!result.ok) {
        if (!result.keepKey) deleteKey.reset();
        setStatus({ kind: "error", message: t(result.error) });
        return;
      }
      deleteKey.reset();
      startNew();
      setStatus({ kind: "success", message: t("customReports.deleted", { name: report.name }) });
      router.refresh();
    });
  };

  const submit = (event: FormEvent) => {
    event.preventDefault();
    save(false);
  };

  if (!siteId) {
    return (
      <Panel title={t("customReports.title")}>
        <EmptyState icon={FileChartColumn} title={t("customReports.noSite.title")} description={t("customReports.noSite.text")} />
      </Panel>
    );
  }

  const allowed = ALLOWED[draft.type];
  const readOnly = open !== null && !open.editable;

  return (
    <div className="grid gap-5 xl:grid-cols-[16rem_1fr]">
      <Panel title={t("customReports.saved")} contentClassName="flex flex-col gap-3">
        <Button variant="outline" className="h-9 justify-start font-normal" onClick={startNew}>
          <Plus className="size-4" aria-hidden />
          {t("customReports.new")}
        </Button>
        {reports.length === 0 ? (
          <p className="text-[13px] text-muted-foreground">{t("customReports.noneSaved")}</p>
        ) : (
          <ul className="flex flex-col gap-1" aria-label={t("customReports.saved")}>
            {reports.map((report) => (
              <li key={report.id}>
                <button
                  type="button"
                  onClick={() => openReport(report)}
                  aria-current={report.id === openId ? "true" : undefined}
                  className={cn(
                    "w-full rounded-md px-2.5 py-1.5 text-left text-sm outline-none hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50",
                    report.id === openId && "bg-violet-50 text-violet-700",
                  )}
                >
                  <span className="block truncate">{report.name}</span>
                  <span className="block text-[12px] text-muted-foreground">{t(typeLabelKeys[report.definition.type])}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </Panel>

      <div className="flex min-w-0 flex-col gap-5">
        <Panel title={t(open ? "customReports.editTitle" : "customReports.buildTitle")}>
          <form onSubmit={submit} className="flex flex-col gap-5" noValidate aria-describedby={`${id}-help`}>
            <p id={`${id}-help`} className="text-[13px] text-muted-foreground">
              {t("customReports.help")}
            </p>

            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm">{t("customReports.field.type")}</legend>
              <div className="flex flex-wrap gap-x-5 gap-y-2">
                {REPORT_TYPES.map((type) => (
                  <label key={type} className="flex items-center gap-2 text-sm">
                    <input
                      type="radio"
                      name={`${id}-type`}
                      value={type}
                      checked={draft.type === type}
                      onChange={() => update(withType(draft, type))}
                      className="accent-violet-600"
                    />
                    {t(typeLabelKeys[type])}
                  </label>
                ))}
              </div>
            </fieldset>

            {draft.type === "breakdown" && (
              <div className="grid gap-4 sm:grid-cols-2">
                <div className="flex flex-col gap-1.5">
                  <Label htmlFor={`${id}-dimension`} className="font-normal">{t("customReports.field.dimension")}</Label>
                  <select
                    id={`${id}-dimension`}
                    className={selectClass}
                    value={draft.dimension}
                    onChange={(event) => update({ ...draft, dimension: event.target.value as FilterDimension })}
                  >
                    {FILTER_DIMENSIONS.map((dimension) => (
                      <option key={dimension} value={dimension}>
                        {t(dimensionLabelKeys[dimension])}
                      </option>
                    ))}
                  </select>
                </div>
                <div className="flex flex-col gap-1.5">
                  <Label htmlFor={`${id}-limit`} className="font-normal">{t("customReports.field.limit")}</Label>
                  <Input
                    id={`${id}-limit`}
                    type="number"
                    min={1}
                    max={MAX_LIMIT}
                    value={draft.limit}
                    onChange={(event) => update({ ...draft, limit: Number(event.target.value) })}
                    className="h-8"
                  />
                </div>
              </div>
            )}

            {draft.type === "timeseries" && (
              <fieldset className="flex flex-col gap-2" aria-describedby={`${id}-interval-hint`}>
                <legend className="mb-1 text-sm">{t("customReports.field.interval")}</legend>
                <div className="flex flex-wrap gap-x-5 gap-y-2">
                  {(["day", "hour"] as const).map((interval) => (
                    <label key={interval} className="flex items-center gap-2 text-sm">
                      <input
                        type="radio"
                        name={`${id}-interval`}
                        value={interval}
                        checked={draft.interval === interval}
                        onChange={() => update({ ...draft, interval })}
                        className="accent-violet-600"
                      />
                      {t(interval === "day" ? "customReports.interval.day" : "customReports.interval.hour")}
                    </label>
                  ))}
                </div>
                <p id={`${id}-interval-hint`} className="text-[12px] text-muted-foreground">
                  {t("customReports.interval.hint")}
                </p>
              </fieldset>
            )}

            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm">{t("customReports.field.metrics")}</legend>
              <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
                {allowed.metrics.map((metric) => {
                  const checked = draft.metrics.includes(metric);
                  return (
                    <label key={metric} className="flex items-center gap-2 text-sm">
                      <input
                        type="checkbox"
                        checked={checked}
                        disabled={checked && draft.metrics.length === 1}
                        onChange={() => update(toggleMetric(draft, metric))}
                        className="accent-violet-600"
                      />
                      {t(metricLabelKeys[metric])}
                    </label>
                  );
                })}
              </div>
            </fieldset>

            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm">{t("customReports.field.filters")}</legend>
              {draft.filters.length === 0 && (
                <p className="text-[13px] text-muted-foreground">{t("customReports.filters.none")}</p>
              )}
              <ol className="flex flex-col gap-2">
                {draft.filters.map((filter, index) => {
                  const number = String(index + 1);
                  const set = (change: Partial<typeof filter>) =>
                    update({
                      ...draft,
                      filters: draft.filters.map((f, i) => (i === index ? { ...f, ...change } : f)),
                    });
                  return (
                    <li key={index} className="grid items-center gap-2 sm:grid-cols-[1fr_1fr_1.4fr_auto]">
                      <select
                        aria-label={t("customReports.filters.dimension", { number })}
                        className={selectClass}
                        value={filter.dimension}
                        onChange={(event) => set({ dimension: event.target.value as FilterDimension })}
                      >
                        {FILTER_DIMENSIONS.map((dimension) => (
                          <option key={dimension} value={dimension}>
                            {t(dimensionLabelKeys[dimension])}
                          </option>
                        ))}
                      </select>
                      <select
                        aria-label={t("customReports.filters.operator", { number })}
                        className={selectClass}
                        value={filter.operator}
                        onChange={(event) => set({ operator: event.target.value as FilterOperator })}
                      >
                        {FILTER_OPERATORS.map((operator) => (
                          <option key={operator} value={operator}>
                            {t(operatorLabelKeys[operator])}
                          </option>
                        ))}
                      </select>
                      <Input
                        aria-label={t("customReports.filters.value", { number })}
                        value={filter.value}
                        maxLength={MAX_FILTER_VALUE_LENGTH}
                        onChange={(event) => set({ value: event.target.value })}
                        className="h-8"
                      />
                      <Button
                        type="button"
                        variant="ghost"
                        size="icon"
                        className="size-8"
                        aria-label={t("customReports.filters.remove", { number })}
                        onClick={() => update({ ...draft, filters: draft.filters.filter((_, i) => i !== index) })}
                      >
                        <X className="size-4" aria-hidden />
                      </Button>
                    </li>
                  );
                })}
              </ol>
              <Button
                type="button"
                variant="outline"
                className="h-8 self-start font-normal"
                disabled={draft.filters.length >= MAX_FILTERS}
                onClick={() =>
                  update({ ...draft, filters: [...draft.filters, { dimension: "page", operator: "is", value: "" }] })
                }
              >
                <Plus className="size-3.5" aria-hidden />
                {t("customReports.filters.add")}
              </Button>
            </fieldset>

            <div className="grid gap-4 sm:grid-cols-3">
              <div className="flex flex-col gap-1.5">
                <Label htmlFor={`${id}-range`} className="font-normal">{t("customReports.field.range")}</Label>
                <select
                  id={`${id}-range`}
                  className={selectClass}
                  value={draft.preset}
                  onChange={(event) => update({ ...draft, preset: event.target.value as ReportPreset })}
                >
                  {REPORT_PRESETS.map((preset) => (
                    <option key={preset} value={preset}>
                      {t(presetLabelKeys[preset])}
                    </option>
                  ))}
                </select>
              </div>
              {draft.preset === "custom" && (
                <>
                  <div className="flex flex-col gap-1.5">
                    <Label htmlFor={`${id}-from`} className="font-normal">{t("customReports.field.from")}</Label>
                    <Input
                      id={`${id}-from`}
                      type="date"
                      value={draft.from}
                      onChange={(event) => update({ ...draft, from: event.target.value })}
                      className="h-8"
                    />
                  </div>
                  <div className="flex flex-col gap-1.5">
                    <Label htmlFor={`${id}-to`} className="font-normal">{t("customReports.field.to")}</Label>
                    <Input
                      id={`${id}-to`}
                      type="date"
                      value={draft.to}
                      onChange={(event) => update({ ...draft, to: event.target.value })}
                      className="h-8"
                    />
                  </div>
                </>
              )}
            </div>

            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm">{t("customReports.field.chart")}</legend>
              <div className="flex flex-wrap gap-x-5 gap-y-2">
                {allowed.charts.map((chart) => (
                  <label key={chart} className="flex items-center gap-2 text-sm">
                    <input
                      type="radio"
                      name={`${id}-chart`}
                      value={chart}
                      checked={draft.chart === chart}
                      onChange={() => update({ ...draft, chart })}
                      className="accent-violet-600"
                    />
                    {t(chartLabelKeys[chart])}
                  </label>
                ))}
              </div>
            </fieldset>

            <div className="flex flex-col gap-3 border-t border-border pt-5">
              <div className="flex flex-col gap-1.5 sm:max-w-sm">
                <Label htmlFor={`${id}-name`} className="font-normal">{t("customReports.field.name")}</Label>
                <Input
                  id={`${id}-name`}
                  value={name}
                  maxLength={MAX_REPORT_NAME_LENGTH}
                  onChange={(event) => {
                    setName(event.target.value);
                    setNameInvalid(false);
                  }}
                  placeholder={t("customReports.field.namePlaceholder")}
                  aria-invalid={nameInvalid ? true : undefined}
                  className="h-9"
                />
              </div>
              {readOnly && <p className="text-[13px] text-muted-foreground">{t("customReports.readOnly")}</p>}
              <div className="flex flex-wrap gap-2">
                <Button type="submit" disabled={pending} className={primaryBtn}>
                  {pending ? t("customReports.saving") : t(open && !readOnly ? "customReports.update" : "customReports.save")}
                </Button>
                {open && (
                  <Button type="button" variant="outline" className="h-9 font-normal" disabled={pending} onClick={() => save(true)}>
                    <Copy className="size-4" aria-hidden />
                    {t("customReports.duplicate")}
                  </Button>
                )}
                {open?.editable && (
                  <Button
                    type="button"
                    variant="outline"
                    className="h-9 font-normal text-red-600 hover:text-red-700"
                    disabled={pending}
                    onClick={() => setConfirmDelete(true)}
                  >
                    <Trash2 className="size-4" aria-hidden />
                    {t("customReports.delete")}
                  </Button>
                )}
              </div>
              <div role="status" aria-live="polite" className="min-h-5 text-sm">
                {status && (
                  <span className={status.kind === "error" ? "text-red-600" : "text-emerald-700"}>{status.message}</span>
                )}
              </div>
            </div>
          </form>
          {open && (
            <p className="mt-4 flex flex-wrap items-center gap-2 text-[13px] text-muted-foreground">
              {t("customReports.reportId")} <code className="font-mono text-foreground">{open.id}</code>
              <CopyButton text={open.id} />
            </p>
          )}
        </Panel>

        <Panel title={t("customReports.preview")}>
          <PreviewBody preview={shown} problem={problem} />
        </Panel>
      </div>

      {confirmDelete && open && (
        <Dialog open onOpenChange={(next) => !next && setConfirmDelete(false)}>
          <DialogContent className="gap-5 p-6 sm:max-w-md">
            <DialogHeader>
              <DialogTitle className="text-base font-medium">{t("customReports.deleteTitle")}</DialogTitle>
              <DialogDescription>{t("customReports.deleteText", { name: open.name })}</DialogDescription>
            </DialogHeader>
            <DialogFooter className="-mx-6 -mb-6 px-6">
              <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>{t("common.cancel")}</DialogClose>
              <Button type="button" disabled={pending} onClick={remove} className="h-9 bg-red-600 px-3 font-normal text-white hover:bg-red-700">
                {t("customReports.deleteConfirm")}
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </div>
  );
}

/** "Name (copy)", within the longest name allowed. */
function copyName(name: string): string {
  const suffix = ` ${t("customReports.copySuffix")}`;
  return `${name.trim().slice(0, MAX_REPORT_NAME_LENGTH - suffix.length)}${suffix}`;
}

function PreviewBody({ preview, problem }: { preview: Preview; problem: MessageKey | null }) {
  if (problem) return <p className="text-sm text-muted-foreground">{t(problem)}</p>;
  if (preview.state === "failed") return <p role="alert" className="text-sm text-red-600">{t(preview.error)}</p>;
  if (preview.state !== "ready") {
    return (
      <p role="status" className="text-sm text-muted-foreground">
        {t("customReports.loading")}
      </p>
    );
  }
  const table = resultTable(preview.results, preview.metrics);
  if (!table || table.rows.length === 0) {
    return <EmptyState icon={FileChartColumn} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  const label = t("customReports.preview");
  if (preview.results.aggregate) {
    return preview.chart === "number" ? <NumberTiles table={table} /> : <ResultsTable table={table} caption={label} />;
  }
  if (preview.chart === "table") return <ResultsTable table={table} caption={label} />;
  if (preview.results.timeseries && preview.chart === "line") return <LineResults table={table} label={label} />;
  return <BarResults table={table} label={label} horizontal={Boolean(preview.results.breakdown)} />;
}

function NumberTiles({ table }: { table: ResultTable }) {
  return (
    <dl className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      {table.rows.map((row) => (
        <div key={row.key} className="rounded-lg border border-border px-4 py-3">
          <dt className="text-[13px] text-muted-foreground">{row.cells[0]}</dt>
          <dd className="mt-1 text-2xl font-medium tabular-nums">{row.cells[1]}</dd>
        </div>
      ))}
    </dl>
  );
}

function ResultsTable({ table, caption }: { table: ResultTable; caption: string }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className="border-b border-border text-left text-[13px] text-muted-foreground">
            {table.columns.map((column, index) => (
              <th key={column} scope="col" className={cn("py-2 font-normal", index > 0 && "text-right")}>
                {column}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {table.rows.map((row) => (
            <tr key={row.key} className="border-b border-border last:border-0">
              <th scope="row" className="py-2 text-left font-normal">
                {row.cells[0]}
              </th>
              {row.cells.slice(1).map((cell, index) => (
                <td key={table.columns[index + 1]} className="py-2 text-right tabular-nums">
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

const isRate = (metric: string) => metric === "bounce_rate";

function LineResults({ table, label }: { table: ResultTable; label: string }) {
  const data = table.points.map((point) => ({ date: point.label.replace(" ", "T"), ...point.values }));
  const series: TrendSeries[] = table.metrics.map((metric, index) => ({
    key: metric,
    label: t(metricLabelKeys[metric]),
    color: COLORS[index % COLORS.length],
    axis: isRate(metric) && table.metrics.some((m) => !isRate(m)) ? "right" : "left",
    format: (value) => formatMetric(metric, value),
  }));
  const counts = table.metrics.filter((metric) => !isRate(metric));
  const max = Math.max(0, ...table.points.flatMap((point) => counts.map((metric) => point.values[metric] ?? 0)));
  const onlyRates = counts.length === 0;
  return (
    <div className="flex flex-col gap-3">
      <TrendLegend series={series} />
      <TrendChart
        label={label}
        data={data}
        series={series}
        yTicks={onlyRates ? [0, 0.25, 0.5, 0.75, 1] : niceTicks(max)}
        yFormat={onlyRates ? (value) => `${Math.round(value * 100)}%` : (value) => value.toLocaleString("en-US")}
        rightTicks={[0, 0.25, 0.5, 0.75, 1]}
        rightFormat={(value) => `${Math.round(value * 100)}%`}
      />
    </div>
  );
}

function BarResults({ table, label, horizontal }: { table: ResultTable; label: string; horizontal: boolean }) {
  const data = table.points.map((point) => ({ label: point.label, ...point.values }));
  const config = Object.fromEntries(
    table.metrics.map((metric, index) => [metric, { label: t(metricLabelKeys[metric]), color: COLORS[index % COLORS.length] }]),
  ) as ChartConfig;
  const legend = table.metrics.map((metric, index) => ({
    key: metric,
    label: t(metricLabelKeys[metric]),
    color: COLORS[index % COLORS.length],
  }));
  const height = horizontal ? Math.max(160, data.length * 36) : 240;
  const tick = { fill: "var(--muted-foreground)", fontSize: 12 };
  return (
    <div className="flex flex-col gap-3">
      <TrendLegend series={legend} />
      <ChartContainer config={config} className="aspect-auto w-full" style={{ height }}>
        <BarChart
          data={data}
          layout={horizontal ? "vertical" : "horizontal"}
          margin={{ top: 4, right: 12, bottom: 0, left: 0 }}
          title={label}
        >
          <CartesianGrid stroke="var(--border)" strokeOpacity={0.8} horizontal={!horizontal} vertical={horizontal} />
          {horizontal ? (
            <>
              <XAxis type="number" tickLine={false} axisLine={false} tick={tick} />
              <YAxis type="category" dataKey="label" width={140} tickLine={false} axisLine={false} tick={tick} />
            </>
          ) : (
            <>
              <XAxis dataKey="label" tickLine={false} axisLine={false} tick={tick} tickMargin={8} />
              <YAxis tickLine={false} axisLine={false} tick={tick} width={44} />
            </>
          )}
          {table.metrics.map((metric, index) => (
            <Bar key={metric} dataKey={metric} fill={COLORS[index % COLORS.length]} radius={3} isAnimationActive={false} />
          ))}
        </BarChart>
      </ChartContainer>
      <ChartDataTable caption={label} columns={table.columns} rows={table.rows.map((row) => row.cells)} />
    </div>
  );
}
