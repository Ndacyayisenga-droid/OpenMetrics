"use client";

import { useState, type FormEvent } from "react";
import { useQueryStates } from "nuqs";
import { usePageTransition } from "@/components/layout/PageTransition";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { EXPLORER_WINDOWS, hasFilters, toExplorerFilters, type ExplorerFilters, type ExplorerWindow } from "@/lib/explorer-filters";
import { t } from "@/lib/messages";
import { explorerFilterParsers } from "@/lib/search-params";

/**
 * The Explorer's filters beyond the event name: page path, country and property, applied together, and the window
 * of the list, applied when chosen. Both load the list again from the server, and the stream with the same filters.
 */
export function ExplorerFilterBar({ filters }: { filters: ExplorerFilters }) {
  const [, setParams] = useQueryStates(explorerFilterParsers);
  const startTransition = usePageTransition();
  const [path, setPath] = useState(filters.path ?? "");
  const [country, setCountry] = useState(filters.country ?? "");
  const [property, setProperty] = useState(filters.property ?? "");
  const [error, setError] = useState<string | null>(null);

  const apply = (next: ExplorerFilters) =>
    void setParams(
      { path: next.path, country: next.country, property: next.property, window: next.window === "7d" ? null : next.window },
      { startTransition },
    );

  const submit = (e: FormEvent) => {
    e.preventDefault();
    const next = toExplorerFilters({ path, country, property, window: filters.window });
    if (country.trim() && !next.country) return setError(t("explorerPage.filters.invalidCountry"));
    if (property.trim() && !next.property) return setError(t("explorerPage.filters.invalidProperty"));
    setError(null);
    apply(next);
  };

  const clear = () => {
    setPath("");
    setCountry("");
    setProperty("");
    setError(null);
    apply({ path: null, country: null, property: null, window: "7d" });
  };

  return (
    <form onSubmit={submit} className="flex flex-col gap-2" aria-label={t("explorerPage.filters.label")}>
      <div className="flex flex-wrap items-center gap-3">
        <Input
          value={path}
          onChange={(e) => setPath(e.target.value)}
          placeholder={t("explorerPage.filters.path")}
          aria-label={t("explorerPage.filters.path")}
          maxLength={2048}
          className="h-9 w-48 bg-card"
        />
        <Input
          value={country}
          onChange={(e) => setCountry(e.target.value)}
          placeholder={t("explorerPage.filters.country")}
          aria-label={t("explorerPage.filters.country")}
          maxLength={2}
          className="h-9 w-28 bg-card uppercase placeholder:normal-case"
        />
        <Input
          value={property}
          onChange={(e) => setProperty(e.target.value)}
          placeholder={t("explorerPage.filters.property")}
          aria-label={t("explorerPage.filters.property")}
          maxLength={512}
          className="h-9 w-52 bg-card"
        />
        <Button type="submit" variant="outline" className="h-9 bg-card px-3 font-normal">
          {t("explorerPage.filters.apply")}
        </Button>
        <Select
          value={filters.window}
          onValueChange={(value) => apply({ ...filters, window: (value as ExplorerWindow | null) ?? "7d" })}
        >
          <SelectTrigger className="h-9 w-40 bg-card" aria-label={t("explorerPage.filters.window")}>
            <SelectValue>{(value: ExplorerWindow) => t(`explorerPage.filters.window.${value}`)}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            {EXPLORER_WINDOWS.map((option) => (
              <SelectItem key={option} value={option}>
                {t(`explorerPage.filters.window.${option}`)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        {hasFilters(filters) && (
          <Button type="button" variant="ghost" className="h-9 px-3 font-normal" onClick={clear}>
            {t("explorerPage.filters.clear")}
          </Button>
        )}
      </div>
      {error && (
        <p role="alert" className="text-[13px] text-destructive">
          {error}
        </p>
      )}
    </form>
  );
}
