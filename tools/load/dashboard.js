// k6: dashboard views at a constant rate (tools/load/README.md). One view is the eight stats requests the web app
// sends for the overview page (apps/web/src/lib/data/stats.ts, getDashboardData): the aggregate of the range and of
// the previous range, the daily series, and the country, page, device, browser and OS breakdowns, sent in parallel.
//
// Environment: API_URL (the backend, for example http://backend-blue:8080), TOKEN_URL (the stand-in issuer's /token),
// SITE_ID, RANGE (7d or 30d), RATE (views per second), DURATION, OUT (the JSON summary's path).
import http from "k6/http";
import { check } from "k6";
import { Trend } from "k6/metrics";

/** How long a whole view takes: until its slowest request has answered. */
const viewDuration = new Trend("view_duration", true);

const rate = Number(__ENV.RATE ?? 1);
const range = __ENV.RANGE ?? "30d";

export const options = {
  scenarios: {
    dashboard: {
      executor: "constant-arrival-rate",
      rate,
      timeUnit: "1s",
      duration: __ENV.DURATION ?? "60s",
      preAllocatedVUs: Math.max(10, rate * 4),
      maxVUs: Math.max(50, rate * 20),
    },
  },
  summaryTrendStats: ["avg", "med", "p(95)", "p(99)", "max"],
};

export function setup() {
  return { token: http.get(__ENV.TOKEN_URL).json("access_token") };
}

/** The previous range of the same length, as the web app asks for it (custom from/to). */
function previousRange() {
  const days = range === "7d" ? 7 : 30;
  const day = 86400000;
  const today = Date.UTC(new Date().getUTCFullYear(), new Date().getUTCMonth(), new Date().getUTCDate());
  const iso = (time) => new Date(time).toISOString().slice(0, 10);
  return `range=custom&from=${iso(today - (2 * days - 1) * day)}&to=${iso(today - days * day)}`;
}

export default function ({ token }) {
  const base = `${__ENV.API_URL}/api/v1/sites/${__ENV.SITE_ID}/stats`;
  const params = (name) => ({ headers: { Authorization: `Bearer ${token}` }, tags: { name } });
  const started = Date.now();
  const responses = http.batch([
    ["GET", `${base}/aggregate?range=${range}`, null, params("aggregate")],
    ["GET", `${base}/aggregate?${previousRange()}`, null, params("aggregate_previous")],
    ["GET", `${base}/timeseries?range=${range}&interval=day`, null, params("timeseries")],
    ...["country", "page", "device", "browser", "os"].map((dimension) =>
      ["GET", `${base}/breakdown?range=${range}&dimension=${dimension}&limit=100`, null, params(`breakdown_${dimension}`)]),
  ]);
  viewDuration.add(Date.now() - started);
  check(responses, { "all 200": (all) => all.every((r) => r.status === 200) });
}

export function handleSummary(data) {
  return { [__ENV.OUT ?? "/out/dashboard.json"]: JSON.stringify({ kind: "dashboard", rate, range, data }) };
}
