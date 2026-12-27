import type { DonutSlice } from "@/components/common/DonutChart";
import type { BreakdownShare } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

// A plain module, not a client one, so that server components (the shared dashboard) can call channelSlices too.

/** The channels of the glossary, each with its legend color. */
const channels: Record<string, { labelKey: MessageKey; color: string }> = {
  organic_search: { labelKey: "acquisition.channel.organic_search", color: "var(--chart-1)" },
  direct: { labelKey: "acquisition.channel.direct", color: "var(--chart-5)" },
  referral: { labelKey: "acquisition.channel.referral", color: "var(--chart-2)" },
  social: { labelKey: "acquisition.channel.social", color: "var(--chart-4)" },
  email: { labelKey: "acquisition.channel.email", color: "var(--chart-3)" },
  paid: { labelKey: "acquisition.channel.paid", color: "#06b6d4" },
};

/** The channel rows as donut slices, with the glossary's names and colors. */
export function channelSlices(rows: readonly BreakdownShare[]): DonutSlice[] {
  return rows.map((row) => {
    const value = row.value ?? "unknown";
    const channel = channels[value];
    return { key: value, label: channel ? t(channel.labelKey) : value, share: row.share, color: channel?.color ?? "var(--muted-foreground)" };
  });
}
