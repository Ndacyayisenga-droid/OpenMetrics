"use client";

import { useState, type FormEvent } from "react";
import { Filter as FilterIcon, Plus, X } from "lucide-react";
import { MetricInfo } from "@/components/common/MetricInfo";
import { SegmentsMenu } from "@/components/filters/SegmentsMenu";
import { useFilters } from "@/components/filters/use-filters";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import type { SavedSegment } from "@/lib/data/types";
import {
  FILTER_DIMENSIONS,
  FILTER_OPERATORS,
  MAX_FILTERS,
  MAX_FILTER_VALUE_LENGTH,
  dimensionLabelKeys,
  filterLabel,
  operatorLabelKeys,
  type FilterDimension,
  type FilterOperator,
} from "@/lib/filters";
import { t } from "@/lib/messages";

const selectClass =
  "h-8 w-full rounded-lg border border-input bg-transparent px-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50";

/**
 * The filters of the page's stats, each removable, with a form to add one, a button that clears them all and, for a
 * site, its saved segments.
 */
export function FilterBar({ siteId, segments = [] }: { siteId?: string; segments?: readonly SavedSegment[] }) {
  const { texts, filters, full, add, remove, clear } = useFilters();

  return (
    <div role="group" aria-label={t("filters.title")} className="flex flex-wrap items-center gap-2">
      <MetricInfo ids={["filters"]} label={t("filters.title")} className="-mr-1" />
      {filters.map((filter, index) => {
        const label = filterLabel(filter);
        return (
          <span
            key={texts[index]}
            className="inline-flex max-w-full items-center gap-1 rounded-full bg-violet-50 py-1 pr-1 pl-3 text-sm text-violet-900 ring-1 ring-violet-200"
          >
            <span className="truncate">{label}</span>
            <button
              type="button"
              onClick={() => remove(texts[index])}
              aria-label={t("filters.remove", { filter: label })}
              className="grid size-5 shrink-0 place-items-center rounded-full outline-none hover:bg-violet-100 focus-visible:ring-3 focus-visible:ring-ring/50"
            >
              <X className="size-3.5" aria-hidden />
            </button>
          </span>
        );
      })}
      {full ? (
        <span className="text-xs text-muted-foreground">{t("filters.max", { max: MAX_FILTERS })}</span>
      ) : (
        <AddFilter onAdd={add} />
      )}
      {siteId && <SegmentsMenu siteId={siteId} segments={segments} />}
      {filters.length > 0 && (
        <Button variant="ghost" size="sm" onClick={clear}>
          {t("filters.clear")}
        </Button>
      )}
    </div>
  );
}

function AddFilter({ onAdd }: { onAdd: ReturnType<typeof useFilters>["add"] }) {
  const [open, setOpen] = useState(false);
  const [dimension, setDimension] = useState<FilterDimension>("page");
  const [operator, setOperator] = useState<FilterOperator>("is");
  const [value, setValue] = useState("");

  function submit(event: FormEvent) {
    event.preventDefault();
    const trimmed = value.trim();
    if (!trimmed) return;
    onAdd({ dimension, operator, value: trimmed });
    setValue("");
    setOpen(false);
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger
        render={
          <Button variant="outline" size="sm">
            {/* Without filters the bar shows only this button; the icon says what it is about. */}
            <FilterIcon className="size-3.5" aria-hidden />
            <Plus className="-ml-1 size-3" aria-hidden />
            {t("filters.add")}
          </Button>
        }
      />
      <PopoverContent align="start" className="w-80">
        <form onSubmit={submit} className="flex flex-col gap-3">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="filter-dimension">{t("filters.dimension")}</Label>
            <select
              id="filter-dimension"
              className={selectClass}
              value={dimension}
              onChange={(event) => setDimension(event.target.value as FilterDimension)}
            >
              {FILTER_DIMENSIONS.map((option) => (
                <option key={option} value={option}>
                  {t(dimensionLabelKeys[option])}
                </option>
              ))}
            </select>
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="filter-operator">{t("filters.operator")}</Label>
            <select
              id="filter-operator"
              className={selectClass}
              value={operator}
              onChange={(event) => setOperator(event.target.value as FilterOperator)}
            >
              {FILTER_OPERATORS.map((option) => (
                <option key={option} value={option}>
                  {t(operatorLabelKeys[option])}
                </option>
              ))}
            </select>
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="filter-value">{t("filters.value")}</Label>
            <Input
              id="filter-value"
              value={value}
              required
              maxLength={MAX_FILTER_VALUE_LENGTH}
              onChange={(event) => setValue(event.target.value)}
            />
          </div>
          <p className="text-xs text-muted-foreground">{t("filters.note")}</p>
          <Button type="submit" size="sm" className="self-end bg-violet-600 text-white hover:bg-violet-700">
            {t("filters.apply")}
          </Button>
        </form>
      </PopoverContent>
    </Popover>
  );
}
