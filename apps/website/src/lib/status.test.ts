import { describe, expect, it, vi } from "vitest";
import { checkComponents, overall } from "./status";

function answering(statuses: Record<string, number | Error>) {
  return vi.fn(async (url: string | URL | Request) => {
    const path = new URL(String(url)).pathname;
    const answer = statuses[path];
    if (answer instanceof Error) throw answer;
    return new Response(null, { status: answer ?? 404 });
  }) as unknown as typeof fetch;
}

const ONE_ORIGIN = { app: "https://open-metrics.example", api: "https://open-metrics.example" };

describe("checkComponents", () => {
  it("is operational when every component answers as it should", async () => {
    const send = answering({ "/t/v1/events": 400, "/api/v1/sites/status-check/stats/aggregate": 401, "/login": 200 });
    const statuses = await checkComponents(ONE_ORIGIN, send);
    expect(statuses.map((status) => [status.id, status.state])).toEqual([
      ["ingest", "operational"],
      ["api", "operational"],
      ["dashboard", "operational"],
    ]);
    expect(overall(statuses)).toBe("operational");
  });

  it("reports a component down on a proxy error or no answer", async () => {
    const send = answering({
      "/t/v1/events": 502,
      "/api/v1/sites/status-check/stats/aggregate": new TypeError("fetch failed"),
      "/login": 302,
    });
    const statuses = await checkComponents(ONE_ORIGIN, send);
    expect(statuses.map((status) => status.state)).toEqual(["down", "down", "down"]);
    expect(overall(statuses)).toBe("down");
  });

  it("sends the API check with an unknown secret key, so the proxy passes it to the backend", async () => {
    const send = answering({ "/t/v1/events": 400, "/api/v1/sites/status-check/stats/aggregate": 401, "/login": 200 });
    await checkComponents(ONE_ORIGIN, send);
    const call = vi.mocked(send).mock.calls.find(([url]) => String(url).includes("/stats/"));
    expect(new Headers(call?.[1]?.headers).get("Authorization")).toMatch(/^Bearer om_sk_/);
    expect(call?.[1]?.redirect).toBe("manual");
  });

  it("checks event collection and the API at their own origin where it differs", async () => {
    const send = answering({ "/t/v1/events": 400, "/api/v1/sites/status-check/stats/aggregate": 401, "/login": 200 });
    const statuses = await checkComponents(
      { app: "https://staging.open-metrics.example", api: "https://api.staging.open-metrics.example" },
      send,
    );
    expect(statuses.every((status) => status.state === "operational")).toBe(true);
    expect(vi.mocked(send).mock.calls.map(([url]) => String(url))).toEqual([
      "https://api.staging.open-metrics.example/t/v1/events",
      "https://api.staging.open-metrics.example/api/v1/sites/status-check/stats/aggregate",
      "https://staging.open-metrics.example/login",
    ]);
  });

  it("checks only the components whose origin is set", async () => {
    const send = answering({ "/login": 200 });
    const statuses = await checkComponents({ app: "https://open-metrics.example", api: null }, send);
    expect(statuses.map((status) => status.state)).toEqual(["unchecked", "unchecked", "operational"]);
    expect(send).toHaveBeenCalledTimes(1);
  });

  it("checks nothing without an origin", async () => {
    const send = answering({});
    const statuses = await checkComponents({ app: null, api: null }, send);
    expect(statuses.every((status) => status.state === "unchecked")).toBe(true);
    expect(overall(statuses)).toBe("unchecked");
    expect(send).not.toHaveBeenCalled();
  });
});
