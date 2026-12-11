import type { StatTone } from "@/lib/dashboard-data";

/** Per-metric accent colours. Stroke values reference theme chart tokens. */
export const tones: Record<StatTone, { stroke: string; iconBg: string; iconFg: string }> = {
  violet: { stroke: "#8b5cf6", iconBg: "bg-violet-100", iconFg: "text-violet-600" },
  blue: { stroke: "var(--chart-1)", iconBg: "bg-blue-100", iconFg: "text-blue-600" },
  green: { stroke: "var(--chart-3)", iconBg: "bg-emerald-100", iconFg: "text-emerald-600" },
  orange: { stroke: "var(--chart-4)", iconBg: "bg-orange-100", iconFg: "text-orange-500" },
};
