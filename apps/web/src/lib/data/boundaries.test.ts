import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

// Phase 1 pages, the layout and the components they render read data only through src/lib/data,
// so the source can switch from mocks to the API without touching them.
const phase1Files = [
  "app/layout.tsx",
  "app/(app)/layout.tsx",
  "app/(app)/page.tsx",
  "app/(app)/websites/page.tsx",
  "app/(app)/billing/page.tsx",
  "app/(app)/settings/page.tsx",
  "components/layout/TopBar.tsx",
  "components/layout/Sidebar.tsx",
  "components/dashboard/StatCard.tsx",
  "components/dashboard/TrafficOverviewCard.tsx",
  "components/dashboard/CountryCard.tsx",
  "components/dashboard/TopPagesCard.tsx",
  "components/dashboard/DevicesCard.tsx",
  "components/dashboard/RecentEventsCard.tsx",
  "components/websites/WebsitesView.tsx",
  "components/websites/AddWebsiteDialog.tsx",
  "components/websites/RemoveWebsiteDialog.tsx",
  "lib/data/site-actions.ts",
  "components/billing/UsageHistoryChart.tsx",
  "components/settings/SettingsView.tsx",
];

describe("Phase 1 pages", () => {
  it.each(phase1Files)("%s does not import the mock data modules", (file) => {
    const source = readFileSync(join(import.meta.dirname, "..", "..", file), "utf8");
    expect(source).not.toMatch(/from "@\/lib\/(dashboard-data|app-data)"/);
  });
});
