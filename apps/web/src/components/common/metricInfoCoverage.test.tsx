import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { BrowsersCard } from "@/components/dashboard/BrowsersCard";
import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { VisitorsNow } from "@/components/dashboard/VisitorsNow";
import { EventBreakdown } from "@/components/events/EventBreakdown";
import { EventsTrendCard } from "@/components/events/EventsTrendCard";

vi.mock("@/lib/data/realtime-actions", () => ({ refreshVisitorsNow: vi.fn() }));

// Every Phase 1 metric shown in the product links to its glossary entry (#64). The stat cards are covered in
// StatCard.test.tsx, the Events page's cards in e2e/events.spec.ts.
describe("cards with metrics", () => {
  it.each([
    ["Traffic Overview", "visitors", <TrafficOverviewCard key="traffic" data={[]} />],
    ["Visitors by Country", "breakdowns", <CountryCard key="countries" items={[]} />],
    ["Top Pages", "breakdowns", <TopPagesCard key="pages" pages={[]} />],
    ["Devices", "breakdowns", <DevicesCard key="devices" items={[]} />],
    ["Browsers & OS", "breakdowns", <BrowsersCard key="browsers" browsers={[]} os={[]} />],
    ["Visitors now", "visitors-now", <VisitorsNow key="now" siteId="s1" initial={1} />],
    ["Events Trend", "custom-events", <EventsTrendCard key="trend" data={[]} />],
    ["Event Breakdown", "custom-events-by-name", <EventBreakdown key="names" names={[]} />],
  ])("%s has an info button linking to the %s entry", async (label, id, card) => {
    render(card);

    await userEvent.click(screen.getByRole("button", { name: `About ${label}` }));

    const links = await screen.findAllByRole("link");
    expect(links.map((a) => a.getAttribute("href"))).toContain(`/glossary#${id}`);
  });
});
