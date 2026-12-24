"use client";

import type { ReactNode } from "react";
import { useFilters } from "@/components/filters/use-filters";
import type { FilterDimension } from "@/lib/filters";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

/**
 * A breakdown value that filters by itself when clicked (click-to-filter). Its text stays its accessible name, so a
 * row reads as before; the title says what clicking does.
 */
export function FilterButton({
  dimension,
  value,
  label,
  className,
  children,
}: {
  dimension: FilterDimension;
  /** The value as the stats API has it, for example a country code. */
  value: string;
  /** The value as shown. */
  label: string;
  className?: string;
  children?: ReactNode;
}) {
  const { select } = useFilters();
  return (
    <button
      type="button"
      onClick={() => select(dimension, value)}
      title={t("filters.filterBy", { value: label })}
      className={cn(
        "max-w-full cursor-pointer truncate rounded-sm text-left outline-none hover:underline hover:underline-offset-2 focus-visible:ring-3 focus-visible:ring-ring/50",
        className,
      )}
    >
      {children ?? label}
    </button>
  );
}
