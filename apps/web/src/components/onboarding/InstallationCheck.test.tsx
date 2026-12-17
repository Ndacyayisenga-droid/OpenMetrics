import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Schemas } from "@openmetrics/api-client";
import { CHECK_MS, InstallationCheck } from "@/components/onboarding/InstallationCheck";

type Installation = Schemas["Installation"];
const actions = vi.hoisted(() => ({ checkInstallation: vi.fn<(siteId: string) => Promise<Installation | null>>() }));
vi.mock("@/lib/data/onboarding-actions", () => actions);

const waiting: Installation = {
  status: "waiting_for_events",
  first_event_at: null,
  last_event_at: null,
  events_last_24_hours: 0,
  checked_at: "2026-12-13T09:31:00Z",
};
const receiving: Installation = {
  status: "receiving",
  first_event_at: "2026-12-13T09:33:12Z",
  last_event_at: "2026-12-13T09:33:12Z",
  events_last_24_hours: 1,
  checked_at: "2026-12-13T09:33:15Z",
};

function setHidden(hidden: boolean) {
  Object.defineProperty(document, "hidden", { configurable: true, get: () => hidden });
}

describe("InstallationCheck", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    actions.checkInstallation.mockReset();
    setHidden(false);
  });
  afterEach(() => vi.useRealTimers());

  it("waits, checks again and then shows the first event with a link to the site's dashboard", async () => {
    // GIVEN
    actions.checkInstallation.mockResolvedValueOnce(waiting).mockResolvedValue(receiving);
    render(<InstallationCheck siteId="s1" initial={waiting} />);
    expect(screen.getByRole("status")).toHaveTextContent(/^Waiting for the first event/);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));
    expect(screen.getByRole("status")).toHaveTextContent(/^Waiting for the first event/);
    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));

    // THEN
    expect(actions.checkInstallation).toHaveBeenCalledTimes(2);
    expect(actions.checkInstallation).toHaveBeenCalledWith("s1");
    expect(screen.getByRole("status")).toHaveTextContent("First event received on Dec 13, 09:33:12 UTC.");
    expect(screen.getByRole("link", { name: "Go to your dashboard" })).toHaveAttribute("href", "/?site=s1");

    // Done: no more checks.
    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS * 3));
    expect(actions.checkInstallation).toHaveBeenCalledTimes(2);
  });

  it("keeps waiting while the status cannot be read", async () => {
    actions.checkInstallation.mockResolvedValueOnce(null).mockRejectedValueOnce(new Error("offline")).mockResolvedValue(receiving);
    render(<InstallationCheck siteId="s1" initial={null} />);

    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS * 2));
    expect(screen.getByRole("status")).toHaveTextContent(/^Waiting for the first event/);

    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));
    expect(screen.getByRole("link", { name: "Go to your dashboard" })).toBeInTheDocument();
  });

  it("does not check while the tab is hidden, and checks as soon as it is shown again", async () => {
    // GIVEN
    actions.checkInstallation.mockResolvedValue(receiving);
    setHidden(true);
    render(<InstallationCheck siteId="s1" initial={waiting} />);

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS * 3));
    expect(actions.checkInstallation).not.toHaveBeenCalled();
    setHidden(false);
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
    });

    // THEN
    expect(actions.checkInstallation).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("link", { name: "Go to your dashboard" })).toBeInTheDocument();
  });

  it("shows success without checking when events already arrive", async () => {
    render(<InstallationCheck siteId="s1" initial={receiving} />);
    expect(screen.getByRole("status")).toHaveTextContent("First event received on Dec 13, 09:33:12 UTC.");

    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS * 2));
    expect(actions.checkInstallation).not.toHaveBeenCalled();
  });

  it("counts events without a recorded first event time as received", () => {
    render(<InstallationCheck siteId="s1" initial={{ ...receiving, status: "no_recent_events", first_event_at: null }} />);
    expect(screen.getByRole("status")).toHaveTextContent("Your website sends events.");
  });
});
