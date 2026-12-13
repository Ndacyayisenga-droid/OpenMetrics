"use client";

import { ChevronDown, FileDown } from "lucide-react";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { t } from "@/lib/messages";

type Row = Record<string, string | number>;

function download(filename: string, content: string, type: string) {
  const url = URL.createObjectURL(new Blob([content], { type }));
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

function toCsv(rows: Row[]): string {
  if (!rows.length) return "";
  const headers = Object.keys(rows[0]);
  const escape = (v: string | number) => `"${String(v).replace(/"/g, '""')}"`;
  return [headers.join(","), ...rows.map((r) => headers.map((h) => escape(r[h] ?? "")).join(","))].join("\n");
}

/** Downloads the given rows as CSV or JSON. */
export function ExportMenu({ rows, filename }: { rows: Row[]; filename: string }) {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger render={<Button variant="outline" className="h-9 gap-2 px-3 font-normal" />}>
        <FileDown className="size-4 text-muted-foreground" aria-hidden />
        {t("common.export")}
        <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-40">
        <DropdownMenuItem onClick={() => download(`${filename}.csv`, toCsv(rows), "text/csv")}>
          {t("common.exportCsv")}
        </DropdownMenuItem>
        <DropdownMenuItem onClick={() => download(`${filename}.json`, JSON.stringify(rows, null, 2), "application/json")}>
          {t("common.exportJson")}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
