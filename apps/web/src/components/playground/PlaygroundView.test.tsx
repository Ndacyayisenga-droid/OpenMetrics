import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { PlaygroundView } from "@/components/playground/PlaygroundView";
import type { TrackingResponse } from "@/lib/playground";
import { UUID_V7 } from "@/lib/uuidv7";

const actions = vi.hoisted(() => ({ sendPlaygroundRequest: vi.fn(), sendTestEvent: vi.fn() }));
vi.mock("@/lib/data/playground-actions", () => actions);

const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

const response = (overrides: Partial<TrackingResponse> = {}): TrackingResponse => ({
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

function renderView(environment: string | null = "staging") {
  render(
    <PlaygroundView siteId="site-1" environment={environment} hostname="shop.example.com" trackingKey="om_pk_test" apiUrl="https://api.example.com" />,
  );
  return screen.getByRole("textbox", { name: "Request body (JSON)" }) as HTMLTextAreaElement;
}

/** Replaces the body; userEvent.type would read braces as key names. */
async function setBody(user: ReturnType<typeof userEvent.setup>, box: HTMLTextAreaElement, text: string) {
  await user.clear(box);
  box.focus();
  await user.paste(text);
}

const eventIds = (body: string) => [...body.matchAll(/"event_id":\s*"([^"]*)"/g)].map((match) => match[1]);

describe("PlaygroundView", () => {
  beforeEach(() => actions.sendPlaygroundRequest.mockReset());

  it("starts from a custom event and switches templates", async () => {
    // GIVEN
    const user = userEvent.setup();
    const box = renderView();

    // THEN
    expect(JSON.parse(box.value).events[0]).toMatchObject({ name: "signup", event_id: expect.stringMatching(UUID_V7) });

    // WHEN
    await user.click(screen.getByRole("button", { name: "Page view" }));

    // THEN
    expect(JSON.parse(box.value).events[0]).toMatchObject({ name: "pageview", url: "https://shop.example.com/pricing" });
    await user.click(screen.getByRole("button", { name: "Purchase" }));
    expect(JSON.parse(box.value).events[0]).toMatchObject({ name: "purchase", revenue: { amount: "49.99", currency: "EUR" } });
    await user.click(screen.getByRole("button", { name: "Custom event" }));
    expect(JSON.parse(box.value).events[0].name).toBe("signup");
  });

  it("sends the body to the environment and shows the accepted events with a link to the Explorer", async () => {
    // GIVEN
    const user = userEvent.setup();
    const box = renderView();
    actions.sendPlaygroundRequest.mockResolvedValue({ ok: true, response: response({ accepted: 2 }) });
    expect(screen.getByText("Send the request to see what ingest answers.")).toBeInTheDocument();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    expect(actions.sendPlaygroundRequest).toHaveBeenCalledWith("site-1", "staging", box.value);
    expect(await screen.findByText("HTTP 202")).toBeInTheDocument();
    expect(screen.getByText("2 accepted, 0 rejected, 0 warnings")).toBeInTheDocument();
    expect(screen.queryByText("Reason code")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "See the events in the Event Explorer" })).toHaveAttribute(
      "href",
      "/explorer?site=site-1&environment=staging",
    );
  });

  it("shows a refused request's reason code and every rejected and warned event", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView();
    actions.sendPlaygroundRequest.mockResolvedValue({
      ok: true,
      response: response({
        status: 422,
        code: "events_rejected",
        title: "No event was accepted",
        detail: "Every event of the request was rejected; see rejected.",
        requestId: "req-1",
        accepted: 0,
        rejected: [{ index: 0, eventId: ID, code: "unknown_event", pointer: "/events/0/name", detail: "No schema for signup." }],
        warnings: [{ index: 1, eventId: null, code: "value_truncated", pointer: null, detail: null }],
      }),
    });

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    expect(await screen.findByText("HTTP 422")).toBeInTheDocument();
    expect(screen.getByText("0 accepted, 1 rejected, 1 warnings")).toBeInTheDocument();
    expect(screen.getByText("events_rejected")).toBeInTheDocument();
    expect(screen.getByText("No event was accepted")).toBeInTheDocument();
    expect(screen.getByText("req-1")).toBeInTheDocument();
    const rejected = screen.getByRole("table", { name: "Rejected events" });
    expect(rejected).toHaveClass("caption-top");
    expect(within(rejected).getAllByRole("row")[1]).toHaveTextContent("#0unknown_event/events/0/nameNo schema for signup.");
    const warnings = screen.getByRole("table", { name: "Warnings" });
    expect(within(warnings).getAllByRole("row")[1]).toHaveTextContent("#1value_truncated——");
    expect(screen.queryByRole("link", { name: "See the events in the Event Explorer" })).not.toBeInTheDocument();
  });

  it("shows when the request could not be sent", async () => {
    const user = userEvent.setup();
    renderView();
    actions.sendPlaygroundRequest.mockResolvedValue({ ok: false, error: "playground.sendFailed" });
    await user.click(screen.getByRole("button", { name: "Send" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("The request could not be sent. Try again in a moment.");
  });

  it("gives every send new event ids unless asked to keep them", async () => {
    // GIVEN
    const user = userEvent.setup();
    const box = renderView();
    actions.sendPlaygroundRequest.mockResolvedValue({ ok: true, response: response() });
    const first = eventIds(box.value);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    const sent = actions.sendPlaygroundRequest.mock.calls[0]![2] as string;
    expect(eventIds(sent)[0]).not.toBe(first[0]);
    expect(eventIds(box.value)).toEqual(eventIds(sent));

    // WHEN
    await user.click(screen.getByRole("switch", { name: "New event_id on every send" }));
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    expect(actions.sendPlaygroundRequest.mock.calls[1]![2]).toBe(sent);
  });

  it("sends an invalid body as written", async () => {
    // GIVEN
    const user = userEvent.setup();
    const box = renderView();
    actions.sendPlaygroundRequest.mockResolvedValue({ ok: true, response: response({ status: 400, code: "invalid_json", accepted: 0 }) });
    await setBody(user, box, '{"events": [');

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    expect(actions.sendPlaygroundRequest).toHaveBeenCalledWith("site-1", "staging", '{"events": [');
    expect(await screen.findByText("invalid_json")).toBeInTheDocument();
    expect(screen.getByText("HTTP 400")).toBeInTheDocument();
    expect(screen.queryByText(/accepted, .* rejected/)).not.toBeInTheDocument();
    expect(screen.getByText("Write a JSON body with an events array to see the code.")).toBeInTheDocument();
  });

  it("disables Send while the request is on its way", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView();
    let resolve: (value: unknown) => void = () => {};
    actions.sendPlaygroundRequest.mockReturnValue(new Promise((r) => (resolve = r)));

    // WHEN
    await user.click(screen.getByRole("button", { name: "Send" }));

    // THEN
    expect(screen.getByRole("button", { name: "Sending…" })).toBeDisabled();
    await act(async () => resolve({ ok: true, response: response() }));
    expect(screen.getByRole("button", { name: "Send" })).toBeEnabled();
  });

  it("shows the code for the body, updated as it changes", async () => {
    // GIVEN
    const user = userEvent.setup();
    const box = renderView();

    // THEN
    const code = () => screen.getByLabelText("Code: JavaScript").textContent;
    expect(screen.getByRole("tab", { name: "JavaScript" })).toBeInTheDocument();
    expect(screen.getByRole("tab", { name: "cURL" })).toBeInTheDocument();
    expect(screen.getByRole("tab", { name: "Node.js" })).toBeInTheDocument();
    expect(code()).toContain('window.openmetrics.track("signup"');

    // WHEN
    await setBody(user, box, `{"events":[{"event_id":"${ID}","name":"checkout"}]}`);

    // THEN
    expect(code()).toContain('window.openmetrics.track("checkout");');
  });

  it("says where the events go, and warns about production", () => {
    renderView("staging");
    expect(screen.getByText("Sends to the staging environment with its tracking key.")).toBeInTheDocument();
  });

  it("warns that production events count", () => {
    renderView(null);
    expect(screen.getByText(/^Sends to production: accepted events count in your statistics and usage\./)).toBeInTheDocument();
  });
});
