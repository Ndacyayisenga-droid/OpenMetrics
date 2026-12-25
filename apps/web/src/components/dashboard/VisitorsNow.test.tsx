import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { REFRESH_MS, VisitorsNow } from "@/components/dashboard/VisitorsNow";

const actions = vi.hoisted(() => ({ refreshVisitorsNow: vi.fn<(siteId: string, environment?: string) => Promise<number | null>>() }));
vi.mock("@/lib/data/realtime-actions", () => actions);

const count = () => screen.getByText("visitors now").previousElementSibling;

function setHidden(hidden: boolean) {
  Object.defineProperty(document, "hidden", { configurable: true, get: () => hidden });
}

describe("VisitorsNow", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    actions.refreshVisitorsNow.mockReset();
    setHidden(false);
  });
  afterEach(() => vi.useRealTimers());

  it("shows the server's count, then the refreshed one", async () => {
    // GIVEN
    actions.refreshVisitorsNow.mockResolvedValue(1234);
    render(<VisitorsNow siteId="s1" initial={7} />);
    expect(count()).toHaveTextContent("7");

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS));

    // THEN
    expect(actions.refreshVisitorsNow).toHaveBeenCalledWith("s1", undefined);
    expect(count()).toHaveTextContent("1,234");
  });

  it("refreshes the count of the environment shown", async () => {
    // GIVEN
    actions.refreshVisitorsNow.mockResolvedValue(2);
    render(<VisitorsNow siteId="s1" environment="staging" initial={1} />);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS));

    // THEN
    expect(actions.refreshVisitorsNow).toHaveBeenCalledWith("s1", "staging");
    expect(count()).toHaveTextContent("2");
  });

  it("shows a dash while the count cannot be read", async () => {
    actions.refreshVisitorsNow.mockRejectedValue(new Error("offline"));
    render(<VisitorsNow siteId="s1" initial={null} />);
    expect(count()).toHaveTextContent("–");

    await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS));
    expect(count()).toHaveTextContent("–");
  });

  it("does not refresh while the tab is hidden, and refreshes when it is shown again", async () => {
    // GIVEN
    actions.refreshVisitorsNow.mockResolvedValue(3);
    render(<VisitorsNow siteId="s1" initial={1} />);
    setHidden(true);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS * 3));

    // THEN
    expect(actions.refreshVisitorsNow).not.toHaveBeenCalled();
    setHidden(false);
    await act(async () => document.dispatchEvent(new Event("visibilitychange")));
    expect(actions.refreshVisitorsNow).toHaveBeenCalledTimes(1);
    expect(count()).toHaveTextContent("3");
  });

  it("stops refreshing once it is gone", async () => {
    const { unmount } = render(<VisitorsNow siteId="s1" initial={1} />);
    unmount();

    await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS * 2));
    expect(actions.refreshVisitorsNow).not.toHaveBeenCalled();
  });
});
