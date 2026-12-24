"use client";

import { useState } from "react";
import { useQueryStates } from "nuqs";
import { ArrowLeftRight, ChevronDown } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { formatShortDate, t, type MessageKey } from "@/lib/messages";
import { COMPARE_MODES, compareParsers, toCompareQuery, type CompareMode } from "@/lib/search-params";
import { CustomRangeDialog } from "@/components/layout/RangePicker";
import { usePageTransition } from "@/components/layout/PageTransition";

/**
 * The comparison of the stats pages, in the URL (`?compare=`, and `?compare_from=` and `?compare_to=` for a custom
 * period). The previous period is the default; "Custom period…" asks for both dates in a dialog first.
 */
export function ComparePicker({ className }: { className?: string }) {
  const [params, setParams] = useQueryStates(compareParsers);
  const startTransition = usePageTransition();
  const query = toCompareQuery(params);
  const mode: CompareMode = query.compare ?? "none";
  const label =
    query.compare === "custom"
      ? `${formatShortDate(query.compare_from!)} – ${formatShortDate(query.compare_to!)}`
      : t(`compare.short.${mode as Exclude<CompareMode, "custom">}` satisfies MessageKey);
  const [open, setOpen] = useState(false);

  const choose = (value: CompareMode) => {
    if (value === "custom") setOpen(true);
    else void setParams({ compare: value, compare_from: null, compare_to: null }, { startTransition });
  };

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger render={<Button variant="outline" className={className} />}>
          <ArrowLeftRight className="size-4 text-muted-foreground" aria-hidden />
          {/* The name keeps the visible comparison (WCAG 2.5.3); below md only the icon is visible. */}
          <span className="sr-only">{t("compare.label")}: </span>
          <span className="sr-only md:not-sr-only">{label}</span>
          <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="w-48">
          <DropdownMenuRadioGroup value={mode} onValueChange={(value: CompareMode) => choose(value)}>
            {COMPARE_MODES.map((value) => (
              <DropdownMenuRadioItem key={value} value={value} closeOnClick>
                {t(`compare.${value}` satisfies MessageKey)}
              </DropdownMenuRadioItem>
            ))}
          </DropdownMenuRadioGroup>
        </DropdownMenuContent>
      </DropdownMenu>
      <CustomRangeDialog
        id="compare"
        title={t("compare.custom.title")}
        text={t("compare.custom.text")}
        open={open}
        onOpenChange={setOpen}
        initial={query.compare === "custom" ? { from: query.compare_from!, to: query.compare_to! } : undefined}
        onApply={(from, to) => {
          setOpen(false);
          void setParams({ compare: "custom", compare_from: from, compare_to: to }, { startTransition });
        }}
      />
    </>
  );
}
