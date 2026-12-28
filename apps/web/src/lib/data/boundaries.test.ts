import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

// Phase 1 pages, the layout and the components they render read data only through src/lib/data,
// so the source can switch from mocks to the API without touching them.
const phase1Files = [
  "app/[lang]/layout.tsx",
  "app/[lang]/(app)/layout.tsx",
  "app/[lang]/(app)/page.tsx",
  "app/[lang]/(app)/websites/page.tsx",
  "app/[lang]/(app)/billing/page.tsx",
  "app/[lang]/(app)/settings/page.tsx",
  "components/layout/TopBar.tsx",
  "components/layout/Sidebar.tsx",
  "components/dashboard/StatCard.tsx",
  "components/dashboard/TrafficOverviewCard.tsx",
  "components/dashboard/CountryCard.tsx",
  "components/dashboard/TopPagesCard.tsx",
  "components/dashboard/DevicesCard.tsx",
  "components/dashboard/BrowsersCard.tsx",
  "components/dashboard/VisitorsNow.tsx",
  "app/[lang]/(app)/events/page.tsx",
  "components/events/EventsTrendCard.tsx",
  "components/events/EventBreakdown.tsx",
  "components/common/StatsRange.tsx",
  "components/websites/WebsitesView.tsx",
  "components/websites/AddWebsiteDialog.tsx",
  "components/websites/RemoveWebsiteDialog.tsx",
  "lib/data/site-actions.ts",
  "lib/data/exclusion-actions.ts",
  "components/websites/settings/ExclusionsCard.tsx",
  "components/billing/UsageHistoryChart.tsx",
  "components/settings/SettingsView.tsx",
  "app/[lang]/(app)/reports/page.tsx",
  "components/reports/ReportsView.tsx",
  "components/reports/AcquisitionTab.tsx",
  "app/[lang]/(app)/explorer/page.tsx",
  "app/[lang]/(app)/explorer/stream/route.ts",
  "components/explorer/ExplorerView.tsx",
  "components/explorer/ExplorerEvents.tsx",
  "components/explorer/EventDetails.tsx",
  "components/explorer/RejectedEvents.tsx",
  "components/explorer/useExplorerStream.ts",
  "lib/data/explorer.ts",
  "lib/data/explorer-actions.ts",
  "lib/explorer-stream.ts",
  "app/[lang]/(app)/schemas/page.tsx",
  "app/[lang]/(app)/schemas/new/page.tsx",
  "app/[lang]/(app)/schemas/[eventName]/page.tsx",
  "app/[lang]/(app)/schemas/[eventName]/edit/page.tsx",
  "components/schemas/SchemasView.tsx",
  "components/schemas/SchemaEditor.tsx",
  "components/schemas/SchemaDetail.tsx",
  "lib/data/schemas.ts",
  "lib/data/schema-actions.ts",
  "app/[lang]/(app)/quality/page.tsx",
  "components/quality/QualityView.tsx",
  "lib/data/quality.ts",
  "lib/data/traffic-spikes.ts",
  "lib/data/spike-actions.ts",
  "components/quality/TrafficSpikeFlags.tsx",
  "app/[lang]/(app)/playground/page.tsx",
  "components/playground/PlaygroundView.tsx",
  "components/explorer/SendTestEvent.tsx",
  "lib/data/playground-actions.ts",
  "lib/data/tracking.ts",
];

describe("Phase 1 pages", () => {
  it.each(phase1Files)("%s does not import the mock data modules", (file) => {
    const source = readFileSync(join(import.meta.dirname, "..", "..", file), "utf8");
    expect(source).not.toMatch(/from "@\/lib\/(dashboard-data|app-data)"/);
  });
});

// The Dashboard and the Events page show only data from the stats API: no samples, and no data the contract lacks.
// So do the Event Explorer (P3-12, #119) the Event Schemas pages (P3-13, #120), the data-quality view (P3-14, #121) and the
// playground (P3-15, #122), from their own endpoints.
const statsFiles = phase1Files.filter((file) =>
  /^(app\/\(app\)\/(page|events\/page|explorer\/|schemas\/|quality\/|playground\/)|components\/(dashboard|events|explorer|schemas|quality|playground))/.test(file),
);

describe("Dashboard, Events page, Event Explorer, Event Schemas, Data quality and Playground", () => {
  it.each(statsFiles)("%s reads no sample data", (file) => {
    const source = readFileSync(join(import.meta.dirname, "..", "..", file), "utf8");
    expect(source).not.toMatch(/from "@\/(lib\/data\/mock-only|components\/common\/SampleData)"/);
  });
});
