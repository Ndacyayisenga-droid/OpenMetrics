import type { ChangeUnit } from "@/lib/data/types";
import { t } from "@/lib/messages";

/**
 * A change with one decimal, without its sign: "12.5%" for a relative change, "2.0 pp" for a rate's change in
 * percentage points.
 */
export function formatChangeAmount(change: number, unit: ChangeUnit = "percent"): string {
  const amount = Math.abs(change).toFixed(1);
  return unit === "points" ? t("stats.changePoints", { value: amount }) : `${amount}%`;
}

/** A signed change, with a typographic minus: "+12.5%", "−2.0 pp", "0.0%". */
export function formatChange(change: number, unit: ChangeUnit = "percent"): string {
  const sign = change > 0 ? "+" : change < 0 ? "−" : "";
  return `${sign}${formatChangeAmount(change, unit)}`;
}
