import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { EventBreakdown } from "@/components/events/EventBreakdown";
import { ExplorerView } from "@/components/explorer/ExplorerView";
import type { TrackedEvent } from "@/lib/app-data";

const state = vi.hoisted(() => ({ events: [] as TrackedEvent[] }));

vi.mock("@/components/common/EventsProvider", () => ({
  useEvents: () => ({ events: state.events, sendTestEvent: vi.fn() }),
}));

const pageview: TrackedEvent = {
  id: "e1",
  name: "pageview",
  website: "example.com",
  time: "2026-12-12T10:00:00Z",
  properties: { path: "/" },
  referrer: "",
  userAgent: "test",
  ip: "",
};

describe("Events page without data", () => {
  it("the event names show the no-data state", () => {
    render(<EventBreakdown names={[]} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });
});

describe("Event Explorer without data", () => {
  it("explains that no events arrived and asks to select an event in the detail panel", () => {
    state.events = [];
    render(<ExplorerView />);

    expect(screen.getByText("No events yet")).toBeInTheDocument();
    expect(screen.getByText("Select an event to inspect its payload.")).toBeInTheDocument();
  });

  it("says nothing matches when the search filters everything out", async () => {
    state.events = [pageview];
    render(<ExplorerView />);

    await userEvent.type(screen.getByRole("textbox", { name: "Search events…" }), "zzz");

    expect(screen.getByText("No matching events")).toBeInTheDocument();
  });
});
