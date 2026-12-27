"use client";

import { createContext, useContext, type ReactNode } from "react";
import { useFilters } from "@/components/filters/use-filters";
import type { FilterDimension } from "@/lib/filters";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

type FilterButtonProps = {
  dimension: FilterDimension;
  /** The value as the stats API has it, for example a country code. */
  value: string;
  /** The value as shown. */
  label: string;
  className?: string;
  children?: ReactNode;
};

const ReadOnly = createContext(false);

/**
 * Shows breakdown values as plain text inside it, for pages without filters such as a shared dashboard, where a filter
 * in the URL would do nothing.
 */
export function NoFilters({ children }: { children: ReactNode }) {
  return <ReadOnly.Provider value>{children}</ReadOnly.Provider>;
}

/**
 * A breakdown value that filters by itself when clicked (click-to-filter). Its text stays its accessible name, so a
 * row reads as before; the title says what clicking does.
 */
export function FilterButton(props: FilterButtonProps) {
  const readOnly = useContext(ReadOnly);
  if (readOnly) return <span className={cn("max-w-full truncate", props.className)}>{props.children ?? props.label}</span>;
  return <Filtering {...props} />;
}

function Filtering({ dimension, value, label, className, children }: FilterButtonProps) {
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
