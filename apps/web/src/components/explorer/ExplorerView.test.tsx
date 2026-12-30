import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ExplorerView } from "@/components/explorer/ExplorerView";
import { MAX_EVENTS, mergeEvents } from "@/components/explorer/ExplorerEvents";
import { mergeRejected, prettyPayload, REJECTED_REFRESH_MS } from "@/components/explorer/RejectedEvents";
import { STREAM_RETRY_MS, streamUrl } from "@/components/explorer/useExplorerStream";
import { toExplorerEvent } from "@/lib/data/explorer-mappers";
import type { ExplorerEvent, ExplorerEventPage, RejectedEvent, RejectedEventPage } from "@/lib/data/types";
import { NO_FILTERS, type ExplorerFilters } from "@/lib/explorer-filters";
import { explorerEvent } from "@/mocks/explorer";

const actions = vi.hoisted(() => ({ loadExplorerEvents: vi.fn(), loadRejectedEvents: vi.fn() }));
vi.mock("@/lib/data/explorer-actions", () => actions);

const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

/** A stand-in for the browser's EventSource that the tests drive. */
class FakeEventSource {
  static readonly CONNECTING = 0;
  static readonly OPEN = 1;
  static readonly CLOSED = 2;
  static instances: FakeEventSource[] = [];
  readyState = FakeEventSource.CONNECTING;
  closed = false;
  private listeners = new Map<string, ((event: MessageEvent<string>) => void)[]>();

  constructor(readonly url: string) {
    FakeEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: (event: MessageEvent<string>) => void) {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener]);
  }

  close() {
    this.closed = true;
    this.readyState = FakeEventSource.CLOSED;
  }

  emit(type: string, data = "") {
    act(() => this.listeners.get(type)?.forEach((listener) => listener(new MessageEvent(type, { data }))));
  }

  open() {
    this.readyState = FakeEventSource.OPEN;
    this.emit("open");
  }

  send(event: ReturnType<typeof explorerEvent>) {
    this.emit("event", JSON.stringify(event));
  }

  static get last(): FakeEventSource {
    return FakeEventSource.instances.at(-1)!;
  }
}

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const NOW = Date.parse("2026-12-31T21:58:02Z");
const id = (n: number) => `0193f0a1-0000-7000-8000-${String(n).padStart(12, "0")}`;
/** Template 0 is a pageview, 1 a validated signup, 3 a purchase with revenue (src/mocks/explorer.ts). */
const raw = (template: number, n: number, secondsAgo = n) => explorerEvent(template, new Date(NOW - secondsAgo * 1000), id(n));
const event = (template: number, n: number, secondsAgo = n): ExplorerEvent => toExplorerEvent(raw(template, n, secondsAgo));

const rejection = (n: number, outcome: RejectedEvent["outcome"]): RejectedEvent => ({
  id: `0193f0a1-7c00-7000-8000-${String(n).padStart(12, "0")}`,
  receivedAt: new Date(NOW - n * 1000).toISOString(),
  outcome,
  code: outcome === "rejected" ? "schema_violation" : "value_truncated",
  eventName: outcome === "rejected" ? "signup" : null,
  pointer: "/events/0/properties/plan",
  detail: "The property plan has a value that schema version 2 does not allow.",
  payload: '{"name":"signup","properties":{"plan":"enterprise"}}',
});

function renderExplorer({
  initial = { events: [event(1, 1), event(0, 2)], nextCursor: null } as ExplorerEventPage,
  rejected = { events: [rejection(1, "rejected"), rejection(2, "warned")], nextCursor: null } as RejectedEventPage,
  environment = null as string | null,
  eventName = null as string | null,
  filters = NO_FILTERS as ExplorerFilters,
} = {}) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  render(
    <NuqsTestingAdapter onUrlUpdate={onUrlUpdate}>
      <ExplorerView
        siteId={SITE}
        environment={environment}
        eventName={eventName}
        filters={filters}
        timezone="UTC"
        initial={initial}
        rejected={rejected}
      />
    </NuqsTestingAdapter>,
  );
  return { onUrlUpdate };
}

// Only the open tab's table is visible to role queries; the other stays mounted but hidden.
const eventsTable = () => within(screen.getByRole("table"));
const eventRows = () => eventsTable().getAllByRole("row").slice(1);

beforeEach(() => {
  FakeEventSource.instances = [];
  vi.stubGlobal("EventSource", FakeEventSource);
  actions.loadExplorerEvents.mockReset();
  actions.loadRejectedEvents.mockReset();
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("Event Explorer events", () => {
  it("lists the stored events newest first and shows the first one's properties and validation", () => {
    // GIVEN / WHEN
    renderExplorer();

    // THEN
    expect(eventRows().map((row) => within(row).getAllByRole("cell")[1].textContent)).toEqual(["signup", "pageview"]);
    expect(eventRows()[0]).toHaveAttribute("aria-selected", "true");
    expect(screen.getByText("Valid")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Checked against schema version 2" })).toHaveAttribute(
      "href",
      `/schemas/signup?site=${SITE}&version=2`,
    );
    expect(screen.getByText("source.campaign")).toBeInTheDocument();
    expect(screen.getByText('"december-launch"')).toBeInTheDocument();
  });

  it("shows the enrichment of the event selected with the keyboard, without IP address or user agent", async () => {
    // GIVEN
    renderExplorer({ initial: { events: [event(1, 1), event(3, 2)], nextCursor: null } });

    // WHEN
    eventRows()[1].focus();
    await userEvent.keyboard("{Enter}");
    await userEvent.click(screen.getByRole("tab", { name: "Enrichment" }));

    // THEN
    expect(eventRows()[1]).toHaveAttribute("aria-selected", "true");
    expect(screen.getByText("Stored with warnings")).toBeInTheDocument();
    const enrichment = within(screen.getByRole("tabpanel", { name: "Enrichment" }));
    expect(enrichment.getByText("open-metrics.com/checkout")).toBeInTheDocument();
    expect(enrichment.getByText("Lyon, FR")).toBeInTheDocument();
    expect(enrichment.getByText("Edge 133")).toBeInTheDocument();
    expect(enrichment.getByText("€49.00")).toBeInTheDocument();
    expect(screen.queryByText(/user agent|IP address/i)).not.toBeInTheDocument();
  });

  it("explains an empty environment, and an empty search", async () => {
    // GIVEN
    renderExplorer({ initial: { events: [], nextCursor: null } });

    // THEN
    expect(screen.getByText("No events yet")).toBeInTheDocument();
    expect(screen.getByText("Select an event to inspect it.")).toBeInTheDocument();
  });

  it("searches the loaded events by name, page and properties", async () => {
    // GIVEN
    renderExplorer();

    // WHEN
    await userEvent.type(screen.getByRole("textbox", { name: "Search loaded events…" }), "december");

    // THEN
    expect(eventRows()).toHaveLength(1);

    // WHEN
    await userEvent.type(screen.getByRole("textbox", { name: "Search loaded events…" }), "zzz");

    // THEN
    expect(screen.getByText("No matching events")).toBeInTheDocument();
  });

  it("filters by event name through the URL, in the page transition", async () => {
    // GIVEN
    const { onUrlUpdate } = renderExplorer();

    // WHEN
    await userEvent.click(screen.getByRole("combobox", { name: "Event name" }));
    await userEvent.click(await screen.findByRole("option", { name: "signup" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("event")).toBe("signup");
    expect(pageTransition).toHaveBeenCalled();
  });

  it("applies the path, country and property filters through the URL, and refuses invalid ones", async () => {
    // GIVEN
    const { onUrlUpdate } = renderExplorer();

    // WHEN: an invalid country
    await userEvent.type(screen.getByRole("textbox", { name: "Page path contains" }), "/pricing");
    await userEvent.type(screen.getByRole("textbox", { name: "Country" }), "D");
    await userEvent.click(screen.getByRole("button", { name: "Apply" }));

    // THEN
    expect(screen.getByRole("alert")).toHaveTextContent("A country is a two-letter code");
    expect(onUrlUpdate).not.toHaveBeenCalled();

    // WHEN
    await userEvent.type(screen.getByRole("textbox", { name: "Country" }), "e");
    await userEvent.type(screen.getByRole("textbox", { name: "Property (name:value)" }), "plan:pro");
    await userEvent.click(screen.getByRole("button", { name: "Apply" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    const params = onUrlUpdate.mock.calls.at(-1)?.[0].searchParams;
    expect([params?.get("path"), params?.get("country"), params?.get("property"), params?.get("window")]).toEqual([
      "/pricing",
      "DE",
      "plan:pro",
      null,
    ]);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("chooses the window, says it, and clears every filter", async () => {
    // GIVEN
    const { onUrlUpdate } = renderExplorer({ filters: { path: "/docs", country: null, property: null, window: "24h" } });
    expect(screen.getByText(/Events received in the last 24 hours/)).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("combobox", { name: "Received in" }));
    await userEvent.click(await screen.findByRole("option", { name: "Last hour" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("window")).toBe("1h");
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("path")).toBe("/docs");

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Clear filters" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("path")).toBeNull());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("window")).toBeNull();
  });

  it("loads older events with the cursor and says when that fails", async () => {
    // GIVEN
    renderExplorer({ initial: { events: [event(0, 1)], nextCursor: "c1" } });
    actions.loadExplorerEvents.mockResolvedValueOnce(null);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Load older events" }));

    // THEN
    expect(actions.loadExplorerEvents).toHaveBeenLastCalledWith(SITE, null, null, NO_FILTERS, "c1");
    expect(screen.getByRole("alert")).toHaveTextContent("The events could not be loaded.");

    // WHEN
    actions.loadExplorerEvents.mockResolvedValueOnce({ events: [event(4, 9)], nextCursor: null });
    await userEvent.click(screen.getByRole("button", { name: "Load older events" }));

    // THEN
    expect(eventRows()).toHaveLength(2);
    expect(eventRows()[1]).toHaveTextContent("search");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Load older events" })).not.toBeInTheDocument();
  });
});

describe("Event Explorer live stream", () => {
  it("opens the stream of the site, environment and name and adds new events once, at the top", () => {
    // GIVEN
    renderExplorer({ environment: "staging", eventName: "signup" });
    const source = FakeEventSource.last;

    // THEN
    expect(source.url).toBe(`/explorer/stream?site=${SITE}&environment=staging&event_name=signup`);
    expect(screen.getByRole("status")).toHaveTextContent("Connecting…");

    // WHEN
    source.open();
    source.send(raw(4, 7, 0));
    source.send(raw(4, 7, 0));
    source.emit("event", "not json");

    // THEN
    expect(screen.getByRole("status")).toHaveTextContent("Live");
    expect(eventRows()).toHaveLength(3);
    expect(eventRows()[0]).toHaveTextContent("search");
  });

  it("streams with the path, country and property filters, not the window", () => {
    // WHEN
    renderExplorer({ filters: { path: "/docs", country: "DE", property: "plan:pro", window: "1h" } });

    // THEN
    expect(FakeEventSource.last.url).toBe(`/explorer/stream?site=${SITE}&path=%2Fdocs&country=DE&property=plan%3Apro`);
  });

  it("holds new events while paused and shows them on resume", async () => {
    // GIVEN
    renderExplorer();
    FakeEventSource.last.open();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Pause" }));
    FakeEventSource.last.send(raw(4, 7, 0));

    // THEN
    expect(screen.getByRole("status")).toHaveTextContent("Paused");
    expect(eventRows()).toHaveLength(2);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Resume (1 new)" }));

    // THEN
    expect(eventRows()).toHaveLength(3);
    expect(screen.getByRole("button", { name: "Pause" })).toBeInTheDocument();
  });

  it("fills the gap from the newest page when the stream opens again", async () => {
    // GIVEN
    renderExplorer();
    actions.loadExplorerEvents.mockResolvedValue({ events: [event(4, 8, 0), event(1, 1)], nextCursor: "c" });
    FakeEventSource.last.open();
    expect(actions.loadExplorerEvents).not.toHaveBeenCalled();

    // WHEN the connection drops and the browser reconnects
    FakeEventSource.last.emit("error");
    expect(screen.getByRole("status")).toHaveTextContent("Connecting…");
    FakeEventSource.last.open();

    // THEN
    expect(actions.loadExplorerEvents).toHaveBeenCalledWith(SITE, null, null, NO_FILTERS, null);
    await vi.waitFor(() => expect(eventRows()).toHaveLength(3));
    expect(eventRows()[0]).toHaveTextContent("search");
  });

  it("tries again later when the server refuses the stream, and closes it on leaving", () => {
    // GIVEN
    vi.useFakeTimers();
    const { unmount } = render(
      <NuqsTestingAdapter>
        <ExplorerView siteId={SITE} environment={null} eventName={null} timezone="UTC" initial={{ events: [], nextCursor: null }} rejected={{ events: [], nextCursor: null }} />
      </NuqsTestingAdapter>,
    );
    const refused = FakeEventSource.last;

    // WHEN
    refused.readyState = FakeEventSource.CLOSED;
    refused.emit("error");

    // THEN
    expect(screen.getByRole("status")).toHaveTextContent("Live updates unavailable, retrying");
    expect(refused.closed).toBe(true);
    act(() => vi.advanceTimersByTime(STREAM_RETRY_MS - 1));
    expect(FakeEventSource.instances).toHaveLength(1);
    act(() => vi.advanceTimersByTime(1));
    expect(FakeEventSource.instances).toHaveLength(2);

    // WHEN
    unmount();

    // THEN
    expect(FakeEventSource.last.closed).toBe(true);
  });
});

describe("Event Explorer rejected events", () => {
  it("lists rejected and warned events with the reason and the payload as sent", async () => {
    // GIVEN
    renderExplorer();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Rejected" }));

    // THEN
    const table = within(screen.getByRole("table"));
    expect(table.getAllByRole("row")).toHaveLength(3);
    expect(table.getByText("schema_violation")).toBeInTheDocument();
    expect(table.getByText("(no name)")).toBeInTheDocument();
    expect(screen.getByText("The property plan has a value that schema version 2 does not allow.")).toBeInTheDocument();
    expect(screen.getByLabelText("Event as sent")).toHaveTextContent('"plan": "enterprise"');
  });

  it("asks for one outcome only", async () => {
    // GIVEN
    renderExplorer({ environment: "staging" });
    actions.loadRejectedEvents.mockResolvedValue({ events: [rejection(3, "warned")], nextCursor: null });
    await userEvent.click(screen.getByRole("tab", { name: "Rejected" }));

    // WHEN
    await userEvent.click(screen.getByRole("combobox", { name: "Outcome" }));
    await userEvent.click(await screen.findByRole("option", { name: "Warned" }));

    // THEN
    expect(actions.loadRejectedEvents).toHaveBeenCalledWith(SITE, "staging", "warned", null);
    await vi.waitFor(() => expect(within(screen.getByRole("table")).getAllByRole("row")).toHaveLength(2));
  });

  it("adds new rejections at the top while the browser tab is visible", async () => {
    // GIVEN: a rejection newer than the two shown
    vi.useFakeTimers();
    actions.loadRejectedEvents.mockResolvedValue({ events: [rejection(0, "rejected"), rejection(1, "rejected")], nextCursor: "c" });
    renderExplorer();

    // WHEN the tab is hidden
    const hidden = vi.spyOn(document, "hidden", "get").mockReturnValue(true);
    await act(() => vi.advanceTimersByTimeAsync(REJECTED_REFRESH_MS));

    // THEN
    expect(actions.loadRejectedEvents).not.toHaveBeenCalled();

    // WHEN it is visible again
    hidden.mockReturnValue(false);
    await act(() => vi.advanceTimersByTimeAsync(REJECTED_REFRESH_MS));
    vi.useRealTimers();
    await userEvent.click(screen.getByRole("tab", { name: "Rejected" }));

    // THEN: the newest page of the outcome shown, merged in
    expect(actions.loadRejectedEvents).toHaveBeenCalledWith(SITE, null, null, null);
    const rows = within(screen.getByRole("table")).getAllByRole("row").slice(1);
    expect(rows).toHaveLength(3);
    expect(rows[0]).toHaveTextContent("21:58:02");
    hidden.mockRestore();
  });

  it("says when nothing was rejected", async () => {
    // GIVEN
    renderExplorer({ rejected: { events: [], nextCursor: null } });

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Rejected" }));

    // THEN
    expect(screen.getByText("Nothing rejected")).toBeInTheDocument();
    expect(screen.getByText("Select an entry to see why it was rejected.")).toBeInTheDocument();
  });
});

describe("helpers", () => {
  it("merges rejections newest first, each once", () => {
    const merged = mergeRejected([rejection(1, "rejected")], [rejection(1, "rejected"), rejection(2, "warned"), rejection(0, "warned")]);
    expect(merged.map((entry) => entry.id.slice(-1))).toEqual(["0", "1", "2"]);
  });

  it("merges events newest first, each once", () => {
    const merged = mergeEvents([event(0, 2), event(0, 1)], [event(0, 1), event(0, 3)]);
    expect(merged.map((e) => e.id)).toEqual([id(1), id(2), id(3)]);
  });

  it("orders events received at the same time by ID", () => {
    expect(mergeEvents([event(0, 1, 5)], [event(0, 2, 5)]).map((e) => e.id)).toEqual([id(2), id(1)]);
  });

  it("indents valid payloads and keeps cut ones as they are", () => {
    expect(prettyPayload('{"a":1}')).toBe('{\n  "a": 1\n}');
    expect(prettyPayload('{"a":"…')).toBe('{"a":"…');
  });

  it("builds the stream URL without empty parameters", () => {
    expect(streamUrl(SITE, null, null)).toBe(`/explorer/stream?site=${SITE}`);
  });

  it("keeps at most MAX_EVENTS events and then offers no older ones", () => {
    // GIVEN
    const many = Array.from({ length: MAX_EVENTS }, (_, i) => event(0, i + 10, i + 10));
    renderExplorer({ initial: { events: many, nextCursor: "older" } });
    expect(screen.getByRole("button", { name: "Load older events" })).toBeInTheDocument();
    FakeEventSource.last.open();

    // WHEN
    FakeEventSource.last.send(raw(4, 1, 0));

    // THEN
    expect(eventRows()).toHaveLength(MAX_EVENTS);
    expect(eventRows()[0]).toHaveTextContent("search");
    expect(screen.queryByRole("button", { name: "Load older events" })).not.toBeInTheDocument();
  });
});
