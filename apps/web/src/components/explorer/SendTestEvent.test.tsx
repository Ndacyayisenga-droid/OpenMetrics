import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SendTestEvent } from "@/components/explorer/SendTestEvent";
import type { TrackingResponse } from "@/lib/playground";

const actions = vi.hoisted(() => ({ sendPlaygroundRequest: vi.fn(), sendTestEvent: vi.fn() }));
vi.mock("@/lib/data/playground-actions", () => actions);

const response = (overrides: Partial<TrackingResponse>): TrackingResponse => ({
  status: 202,
  code: null,
  title: null,
  detail: null,
  requestId: null,
  accepted: 1,
  rejected: [],
  warnings: [],
  ...overrides,
});

describe("SendTestEvent", () => {
  beforeEach(() => actions.sendTestEvent.mockReset());

  it("sends a test event to the environment and says it was accepted", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SendTestEvent siteId="site-1" environment="staging" />);
    actions.sendTestEvent.mockResolvedValue({ ok: true, response: response({}) });
    expect(screen.getByRole("status")).toBeEmptyDOMElement();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send test event" }));

    // THEN
    expect(actions.sendTestEvent).toHaveBeenCalledWith("site-1", "staging");
    expect(screen.getByRole("status")).toHaveTextContent("Accepted: test_event shows in the list in a few seconds.");
  });

  it.each([
    ["an event's reason code", response({ status: 422, code: "events_rejected", accepted: 0, rejected: [{ index: 0, eventId: null, code: "unknown_event", pointer: null, detail: null }] }), "unknown_event"],
    ["the request's reason code", response({ status: 429, code: "rate_limited", accepted: 0 }), "rate_limited"],
    ["the status without a code", response({ status: 502, accepted: 0 }), "HTTP 502"],
  ])("names %s when it was rejected", async (_, answer, code) => {
    const user = userEvent.setup();
    render(<SendTestEvent siteId="site-1" environment={null} />);
    actions.sendTestEvent.mockResolvedValue({ ok: true, response: answer });
    await user.click(screen.getByRole("button", { name: "Send test event" }));
    expect(screen.getByRole("status")).toHaveTextContent(`Rejected: ${code}. See the Rejected tab.`);
  });

  it("says when it could not be sent", async () => {
    const user = userEvent.setup();
    render(<SendTestEvent siteId="site-1" environment={null} />);
    actions.sendTestEvent.mockResolvedValue({ ok: false, error: "playground.sendFailed" });
    await user.click(screen.getByRole("button", { name: "Send test event" }));
    expect(screen.getByRole("status")).toHaveTextContent("The request could not be sent. Try again in a moment.");
  });

  it("disables the button while sending", async () => {
    const user = userEvent.setup();
    render(<SendTestEvent siteId="site-1" environment={null} />);
    let resolve: (value: unknown) => void = () => {};
    actions.sendTestEvent.mockReturnValue(new Promise((r) => (resolve = r)));
    await user.click(screen.getByRole("button", { name: "Send test event" }));
    expect(screen.getByRole("button", { name: "Sending…" })).toBeDisabled();
    await act(async () => resolve({ ok: true, response: response({}) }));
    expect(screen.getByRole("button", { name: "Send test event" })).toBeEnabled();
  });
});
