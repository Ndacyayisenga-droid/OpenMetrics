import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { TrafficSpikeFlags } from "@/components/quality/TrafficSpikeFlags";
import type { TrafficSpike } from "@/lib/data/types";

const actions = vi.hoisted(() => ({ deleteSpikeDay: vi.fn() }));
vi.mock("@/lib/data/spike-actions", () => actions);

const spike: TrafficSpike = {
  date: "2026-12-19",
  events: 14820,
  expected: 2640,
  ratio: 5.6,
  peakHour: 3,
  peakHourEvents: 11904,
};

describe("TrafficSpikeFlags", () => {
  beforeEach(() => actions.deleteSpikeDay.mockReset());

  it("shows nothing without flagged days unless asked to", () => {
    // GIVEN
    const { container, rerender } = render(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[]} />);

    // THEN
    expect(container).toBeEmptyDOMElement();
    rerender(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[]} showEmpty />);
    expect(screen.getByRole("region", { name: "Unusual traffic" })).toHaveTextContent(
      "No day of the last 30 had far more traffic than normal.",
    );
  });

  it("shows a flagged day with its events, the usual events and the peak hour", () => {
    // WHEN
    render(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[spike]} />);

    // THEN
    const item = screen.getByRole("listitem");
    expect(item).toHaveTextContent("14,820 events, 5.6× the usual 2,640; most around 03:00 site time (11,904 events).");
    expect(within(item).getByRole("button", { name: "Delete this day's events" })).toBeInTheDocument();
  });

  it("requests the deletion of the flagged date only after confirmation", async () => {
    // GIVEN
    actions.deleteSpikeDay.mockResolvedValue({ ok: true });
    render(<TrafficSpikeFlags siteId="site-1" environment="staging" spikes={[spike]} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete this day's events" }));
    const dialog = await screen.findByRole("dialog");

    // THEN nothing is requested until confirmed
    expect(dialog).toHaveTextContent("the staging environment received on");
    expect(actions.deleteSpikeDay).not.toHaveBeenCalled();
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete events" }));
    expect(actions.deleteSpikeDay).toHaveBeenCalledWith("site-1", "staging", "2026-12-19", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Deletion requested");
    expect(screen.queryByRole("button", { name: "Delete this day's events" })).not.toBeInTheDocument();
  });

  it("sends production when no environment is selected", async () => {
    // GIVEN
    actions.deleteSpikeDay.mockResolvedValue({ ok: true });
    render(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[spike]} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete this day's events" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Delete events" }));

    // THEN
    expect(actions.deleteSpikeDay).toHaveBeenCalledWith("site-1", "production", "2026-12-19", expect.any(String));
  });

  it("does nothing when cancelled", async () => {
    // GIVEN
    render(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[spike]} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete this day's events" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Cancel" }));

    // THEN
    expect(actions.deleteSpikeDay).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "Delete this day's events" })).toBeInTheDocument();
  });

  it("explains a refusal and keeps the key only when the API allows it", async () => {
    // GIVEN
    actions.deleteSpikeDay
      .mockResolvedValueOnce({ ok: false, error: "spikes.deleteForbidden", keepKey: false })
      .mockResolvedValueOnce({ ok: false, error: "spikes.deleteFailed", keepKey: true })
      .mockResolvedValueOnce({ ok: true });
    render(<TrafficSpikeFlags siteId="site-1" environment={null} spikes={[spike]} />);
    await userEvent.click(screen.getByRole("button", { name: "Delete this day's events" }));
    const dialog = await screen.findByRole("dialog");
    const confirm = within(dialog).getByRole("button", { name: "Delete events" });

    // WHEN
    await userEvent.click(confirm);

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("Only owners and admins can delete data.");
    await userEvent.click(confirm);
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("The deletion could not be requested.");
    await userEvent.click(confirm);
    const keys = actions.deleteSpikeDay.mock.calls.map((call) => call[3]);
    expect(keys[1]).not.toBe(keys[0]);
    expect(keys[2]).toBe(keys[1]);
  });
});
