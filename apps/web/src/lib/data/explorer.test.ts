import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { loadExplorerEvents, loadRejectedEvents } from "@/lib/data/explorer-actions";
import { EXPLORER_PAGE_SIZE, getExplorerEvents, getRejectedEvents } from "@/lib/data/explorer";
import { NO_FILTERS } from "@/lib/explorer-filters";

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

describe("getExplorerEvents", () => {
  it("maps a page of the seeded events and its cursor", async () => {
    // WHEN
    const page = await getExplorerEvents(SITE, { environment: null, eventName: null, filters: NO_FILTERS, cursor: null });

    // THEN
    expect(page.events).toHaveLength(EXPLORER_PAGE_SIZE);
    expect(page.nextCursor).toBe(String(EXPLORER_PAGE_SIZE));
    expect(page.events[0]).toMatchObject({
      name: "pageview",
      receivedAt: "2026-12-31T21:58:02.000Z",
      page: { hostname: "open-metrics.com", path: "/pricing" },
      referrer: { hostname: "google.com", path: "/" },
      browserVersion: "133",
      deviceType: "desktop",
      schemaVersion: null,
      validationStatus: "unvalidated",
    });
    expect(page.events[3]).toMatchObject({ name: "purchase", revenue: { amount: "49.00", currency: "EUR" }, schemaVersion: 1 });
  });

  it("sends the environment, name, filters, window, cursor and page size as the contract names them", async () => {
    // GIVEN
    let url: URL | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/events", ({ request }) => {
        url = new URL(request.url);
        return HttpResponse.json({ data: [], next_cursor: null });
      }),
    );

    // WHEN
    await getExplorerEvents(SITE, {
      environment: "staging",
      eventName: "signup",
      filters: { path: "/pricing", country: "DE", property: "plan:pro", window: "24h" },
      cursor: "abc",
    });

    // THEN
    expect(Object.fromEntries(url!.searchParams)).toEqual({
      environment: "staging",
      event_name: "signup",
      path: "/pricing",
      country: "DE",
      property: "plan:pro",
      window: "24h",
      cursor: "abc",
      limit: String(EXPLORER_PAGE_SIZE),
    });

    // WHEN production, all names, first page
    await getExplorerEvents(SITE, { environment: "production", eventName: null, filters: NO_FILTERS, cursor: null });

    // THEN
    expect(Object.fromEntries(url!.searchParams)).toEqual({ limit: String(EXPLORER_PAGE_SIZE) });
  });
});

describe("getRejectedEvents", () => {
  it("maps the contract's example diagnostics, of one outcome when asked", async () => {
    // WHEN
    const all = await getRejectedEvents(SITE, { environment: null, outcome: null, cursor: null });
    const warned = await getRejectedEvents(SITE, { environment: null, outcome: "warned", cursor: null });

    // THEN
    expect(all.events.map((event) => event.outcome)).toEqual(["rejected", "warned"]);
    expect(all.events[0]).toMatchObject({
      code: "schema_violation",
      eventName: "signup",
      pointer: "/events/0/properties/plan",
      receivedAt: "2026-12-25T10:15:02.120Z",
    });
    expect(all.nextCursor).toBeNull();
    expect(warned.events.map((event) => event.code)).toEqual(["value_truncated"]);
  });
});

describe("Explorer actions", () => {
  it("load further pages and keep only valid outcomes", async () => {
    // WHEN
    const second = await loadExplorerEvents(SITE, "", "", NO_FILTERS, String(EXPLORER_PAGE_SIZE));
    const rejected = await loadRejectedEvents(SITE, null, "rejected", null);
    const anyOutcome = await loadRejectedEvents(SITE, null, "everything", null);

    // THEN
    expect(second?.events).toHaveLength(10);
    expect(second?.nextCursor).toBeNull();
    expect(rejected?.events.map((event) => event.outcome)).toEqual(["rejected"]);
    expect(anyOutcome?.events).toHaveLength(2);
  });

  it("filter the seeded events, dropping invalid filters", async () => {
    // WHEN
    const docs = await loadExplorerEvents(SITE, null, null, { path: "DOCS", country: null, property: null, window: "1h" }, null);
    const invalid = await loadExplorerEvents(SITE, null, null, { path: null, country: "germany", property: "no-colon", window: "1y" as "7d" }, null);

    // THEN
    expect(docs?.events.length).toBeGreaterThan(0);
    expect(docs?.events.every((event) => event.page.path.includes("/docs"))).toBe(true);
    expect(invalid?.events).toHaveLength(EXPLORER_PAGE_SIZE);
  });

  it("answer null when the backend refuses, for example another site", async () => {
    expect(await loadExplorerEvents("0193b9f0-0000-7000-8000-000000000000", null, null, NO_FILTERS, null)).toBeNull();
    expect(await loadRejectedEvents("0193b9f0-0000-7000-8000-000000000000", null, null, null)).toBeNull();
  });
});
