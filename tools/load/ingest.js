// k6: tracking requests at a constant rate (tools/load/README.md). Each request carries one page view, as the
// tracker sends them, with a browser's Origin and a User-Agent that varies so visitors differ.
//
// Environment: INGEST_URL (for example https://localhost/t/v1/events), TRACKING_KEY, RATE (requests per second),
// DURATION (for example 60s), OUT (the JSON summary's path), CADDY_ADDRESS (optional: where `localhost` resolves to,
// for running inside the stack's network).
import http from "k6/http";
import { check } from "k6";
import { Counter } from "k6/metrics";

const rate = Number(__ENV.RATE ?? 100);
const accepted = new Counter("events_accepted");
/** Requests by answer, tagged with the status (0: no answer), to tell rate limits, overload and rejections apart. */
const answers = new Counter("ingest_answers");
let logged = 0;

export const options = {
  insecureSkipTLSVerify: true,
  hosts: __ENV.CADDY_ADDRESS ? { localhost: __ENV.CADDY_ADDRESS } : {},
  discardResponseBodies: false,
  scenarios: {
    ingest: {
      executor: "constant-arrival-rate",
      rate,
      timeUnit: "1s",
      duration: __ENV.DURATION ?? "60s",
      preAllocatedVUs: Math.max(20, rate),
      maxVUs: Math.max(100, rate * 4),
    },
  },
  summaryTrendStats: ["avg", "med", "p(95)", "p(99)", "max"],
  // A sub-metric per status, so the summary counts the answers of each kind.
  thresholds: Object.fromEntries(["0", "202", "400", "403", "413", "422", "429", "502", "503", "504"]
    .map((status) => [`ingest_answers{status:${status}}`, ["count>=0"]])),
};

/** A UUIDv7 (RFC 9562): 48 bits of Unix milliseconds, then random bits. */
function uuidv7() {
  const hex = Date.now().toString(16).padStart(12, "0");
  const random = Array.from({ length: 20 }, () => Math.floor(Math.random() * 16).toString(16)).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-7${random.slice(0, 3)}-${((parseInt(random[3], 16) & 3) | 8).toString(16)}${random.slice(4, 7)}-${random.slice(7, 19)}`;
}

export default function () {
  const page = Math.floor(Math.random() * 200);
  const response = http.post(
    __ENV.INGEST_URL,
    JSON.stringify({ events: [{ event_id: uuidv7(), name: "pageview", url: `https://load.example/p/${page}`, referrer: "https://www.example.org/" }] }),
    {
      headers: {
        "Content-Type": "application/json",
        "X-OM-Key": __ENV.TRACKING_KEY,
        Origin: "https://load.example",
        "User-Agent": `Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.${__VU}.${__ITER % 50} Safari/537.36`,
      },
      tags: { name: "ingest" },
    },
  );
  const ok = check(response, { "202 accepted": (r) => r.status === 202 && r.json("accepted") === 1 });
  answers.add(1, { status: String(response.status) });
  if (ok) accepted.add(1);
  else if (logged++ < 3) console.warn(`Not accepted: ${response.status} ${response.error} ${String(response.body).slice(0, 300)}`);
}

export function handleSummary(data) {
  return { [__ENV.OUT ?? "/out/ingest.json"]: JSON.stringify({ kind: "ingest", rate, data }) };
}
