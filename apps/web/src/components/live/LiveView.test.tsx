import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LIVE_REFRESH_MS, LiveView } from "@/components/live/LiveView";
import type { LiveData } from "@/lib/data/types";

const actions = vi.hoisted(() => ({ refreshLive: vi.fn<(siteId: string) => Promise<LiveData | null>>() }));
vi.mock("@/lib/data/live-actions", () => actions);

/** 30 minutes from 10:33 UTC, with pageviews only in the last one unless given. */
function live(visitorsNow: number, last = { pageviews: 3, visitors: 2 }): LiveData {
  return {
    visitorsNow,
    asOf: "2026-12-13T11:02:50Z",
    minutes: Array.from({ length: 30 }, (_, index) => {
      const minute = new Date(Date.UTC(2026, 11, 13, 10, 33 + index)).toISOString();
      return index === 29 ? { minute, ...last } : { minute, pageviews: 0, visitors: 0 };
    }),
    pages: [
      { page: "/", visitors: 18, pageviews: 26 },
      { page: "/pricing", visitors: 9, pageviews: 1200 },
    ],
    sources: [
      { source: null, visitors: 14 },
      { source: "google.com", visitors: 11 },
    ],
  };
}

const count = () => screen.getByText("visitors now").previousElementSibling;

const rowsOf = (name: string) =>
  [...screen.getByRole("table", { name }).querySelectorAll("tbody tr")].map((row) =>
    [...row.children].map((cell) => cell.textContent),
  );

function setHidden(hidden: boolean) {
  Object.defineProperty(document, "hidden", { configurable: true, get: () => hidden });
}

describe("LiveView", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    actions.refreshLive.mockReset();
    setHidden(false);
  });
  afterEach(() => vi.useRealTimers());

  it("shows visitors now, the minutes on the site's clock, and the top pages and sources", () => {
    render(<LiveView siteId="s1" timezone="Europe/Berlin" initial={live(7)} />);

    expect(count()).toHaveTextContent("7");
    expect(screen.getByText("Updated at 12:02:50")).toBeInTheDocument();
    const minutes = rowsOf("Pageviews per minute, last 30 minutes");
    expect(minutes).toHaveLength(30);
    expect(minutes[0]).toEqual(["11:33", "0", "0"]);
    expect(minutes[29]).toEqual(["12:02", "3", "2"]);
    expect(rowsOf("Top pages, last 30 minutes")).toEqual([
      ["/", "18", "26"],
      ["/pricing", "9", "1,200"],
    ]);
    expect(rowsOf("Top sources, last 30 minutes")).toEqual([
      ["Direct", "14"],
      ["google.com", "11"],
    ]);
    expect(screen.queryByText("No visitors in the last 30 minutes.")).not.toBeInTheDocument();
  });

  it("refreshes every few seconds", async () => {
    // GIVEN
    actions.refreshLive.mockResolvedValue(live(12));
    render(<LiveView siteId="s1" timezone="UTC" initial={live(7)} />);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(LIVE_REFRESH_MS));

    // THEN
    expect(actions.refreshLive).toHaveBeenCalledWith("s1", undefined, undefined);
    expect(count()).toHaveTextContent("12");
  });

  it("refreshes the chosen environment with the page's filters", async () => {
    // GIVEN
    actions.refreshLive.mockResolvedValue(live(3));
    render(<LiveView siteId="s1" environment="staging" filter={["page:is:/pricing"]} timezone="UTC" initial={live(1)} />);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(LIVE_REFRESH_MS));

    // THEN
    expect(actions.refreshLive).toHaveBeenCalledWith("s1", "staging", ["page:is:/pricing"]);
  });

  it("says when nothing happened in the last 30 minutes", () => {
    const quiet = { ...live(0, { pageviews: 0, visitors: 0 }), pages: [], sources: [] };
    render(<LiveView siteId="s1" timezone="UTC" initial={quiet} />);

    expect(screen.getAllByText("No visitors in the last 30 minutes.")).toHaveLength(3);
  });

  it("counts a minute with custom events only as activity", () => {
    const events = { ...live(1, { pageviews: 0, visitors: 1 }), pages: [], sources: [] };
    render(<LiveView siteId="s1" timezone="UTC" initial={events} />);

    // THEN: only the two lists are empty
    expect(screen.getAllByText("No visitors in the last 30 minutes.")).toHaveLength(2);
  });

  it("says when a refresh fails instead of showing old numbers as current", async () => {
    // GIVEN
    actions.refreshLive.mockResolvedValue(null);
    render(<LiveView siteId="s1" timezone="UTC" initial={live(7)} />);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(LIVE_REFRESH_MS));

    // THEN
    expect(count()).toHaveTextContent("–");
    expect(screen.getByRole("alert")).toHaveTextContent("The live numbers could not be loaded.");
  });

  it("says when the numbers cannot be read, and tries again", async () => {
    // GIVEN
    actions.refreshLive.mockResolvedValue(live(4));
    render(<LiveView siteId="s1" timezone="UTC" initial={null} />);
    expect(count()).toHaveTextContent("–");
    expect(screen.getByRole("alert")).toHaveTextContent("The live numbers could not be loaded.");

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(LIVE_REFRESH_MS));

    // THEN
    expect(count()).toHaveTextContent("4");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("pauses while the tab is hidden, and refreshes when it is shown again", async () => {
    // GIVEN
    actions.refreshLive.mockResolvedValue(live(3));
    render(<LiveView siteId="s1" timezone="UTC" initial={live(1)} />);
    setHidden(true);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(LIVE_REFRESH_MS * 3));

    // THEN
    expect(actions.refreshLive).not.toHaveBeenCalled();
    expect(screen.getByText("Paused while this tab is in the background.")).toBeInTheDocument();
    setHidden(false);
    await act(async () => document.dispatchEvent(new Event("visibilitychange")));
    expect(actions.refreshLive).toHaveBeenCalledTimes(1);
    expect(count()).toHaveTextContent("3");
  });
});
