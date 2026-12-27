import type { MessageKey } from "@/lib/messages";

/**
 * The tabs of the Reports page, in order; `?tab=` opens one of them, as the links in report emails do. A plain module,
 * so the server page can read it (a value exported from a client component is only a reference on the server).
 */
export const REPORTS_TABS: readonly { value: string; labelKey: MessageKey }[] = [
  { value: "overview", labelKey: "reportsPage.tabOverview" },
  { value: "acquisition", labelKey: "reportsPage.tabAcquisition" },
  { value: "engagement", labelKey: "reportsPage.tabEngagement" },
  { value: "locations", labelKey: "reportsPage.tabLocations" },
  { value: "conversions", labelKey: "reportsPage.tabConversions" },
  { value: "custom", labelKey: "reportsPage.tabCustom" },
  { value: "email", labelKey: "reportsPage.tabEmail" },
];

/** The tab of a `?tab=` value; Overview for anything else, and for Email reports when `emails` is false. */
export function reportsTab(value: string | string[] | undefined, emails: boolean): string {
  const tab = typeof value === "string" ? value : undefined;
  return REPORTS_TABS.some((entry) => entry.value === tab) && (tab !== "email" || emails) ? (tab as string) : "overview";
}
