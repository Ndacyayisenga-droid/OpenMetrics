import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Schemas } from "@openmetrics/api-client";
import { CHECK_MS, InstallationCheck } from "@/components/onboarding/InstallationCheck";
import type { Rejection } from "@/lib/data/onboarding-actions";

type Installation = Schemas["Installation"];
const actions = vi.hoisted(() => ({
  checkInstallation: vi.fn<(siteId: string) => Promise<Installation | null>>(),
  recentRejections: vi.fn<(siteId: string) => Promise<Rejection[]>>(),
}));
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
    actions.recentRejections.mockReset().mockResolvedValue([]);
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

  it("shows rejected events and the troubleshooting while waiting, updated with each check", async () => {
    // GIVEN
    const rejection: Rejection = {
      id: "d1",
      receivedAt: "2026-12-13T09:32:00Z",
      code: "hostname_not_allowed",
      detail: "The hostname of url is not one of the site's hostnames.",
    };
    actions.checkInstallation.mockResolvedValue(waiting);
    actions.recentRejections.mockResolvedValue([rejection]);
    render(<InstallationCheck siteId="s1" initial={waiting} troubleshooting={<p>Troubleshooting</p>} />);
    expect(screen.getByText("Troubleshooting")).toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "Events arrived but were rejected" })).not.toBeInTheDocument();

    // WHEN
    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));

    // THEN
    expect(actions.recentRejections).toHaveBeenCalledWith("s1");
    const region = screen.getByRole("region", { name: "Events arrived but were rejected" });
    expect(region).toHaveTextContent("hostname_not_allowed · Dec 13, 09:32:00 UTC");
    expect(region).toHaveTextContent("The hostname of url is not one of the site's hostnames.");
    expect(screen.getByRole("link", { name: "See rejected events in the Event Explorer" })).toHaveAttribute("href", "/explorer?site=s1");
  });

  it("keeps the rejected events it has when they cannot be read", async () => {
    const rejection: Rejection = { id: "d1", receivedAt: "2026-12-13T09:32:00Z", code: "schema_violation", detail: null };
    actions.checkInstallation.mockResolvedValue(waiting);
    actions.recentRejections.mockRejectedValue(new Error("offline"));
    render(<InstallationCheck siteId="s1" initial={waiting} initialRejections={[rejection]} />);

    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));

    expect(screen.getByRole("region", { name: "Events arrived but were rejected" })).toHaveTextContent("schema_violation");
  });

  it("replaces the troubleshooting with the next steps once the first event arrived", async () => {
    actions.checkInstallation.mockResolvedValue(receiving);
    render(<InstallationCheck siteId="s1" initial={waiting} troubleshooting={<p>Troubleshooting</p>} />);

    await act(() => vi.advanceTimersByTimeAsync(CHECK_MS));

    expect(screen.queryByText("Troubleshooting")).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Next steps" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Set up goals" })).toHaveAttribute("href", "/goals?site=s1");
    expect(screen.getByRole("link", { name: "Invite your team" })).toHaveAttribute("href", "/settings?site=s1&tab=team");
    expect(screen.getByRole("link", { name: "Check privacy settings" })).toHaveAttribute("href", "/settings?site=s1&tab=privacy");
  });
});
