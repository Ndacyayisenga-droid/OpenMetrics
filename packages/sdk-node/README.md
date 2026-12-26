# @openmetrics/node

Send events to [Open Metrics](https://github.com/Ndacyayisenga-droid/OpenMetrics), the privacy-friendly analytics without cookies, from a Node.js server. Events are sent in batches and delivered at least once while the process runs: retries with backoff, a bounded buffer, and a flush on shutdown. For browsers, use [`@openmetrics/tracker`](../tracker) or the framework packages.

## Install

```sh
npm install @openmetrics/node
```

Node.js 18 or later. The package is an ES module; CommonJS code can `require()` it on Node.js 20.19, 22.12 and later, or `import()` it.

## Use

Create one client per process with a secret API key that has the scope `events:write` (created by an owner or admin on API & SDKs), the website's tracking key (`om_pk_…`), and the address of the ingest API:

```ts
import { OpenMetrics } from "@openmetrics/node";

const openMetrics = new OpenMetrics({
  apiKey: process.env.OPENMETRICS_API_KEY, // om_sk_…, keep it on the server
  trackingKey: "om_pk_…",
  api: "https://…",
});
```

Track events where they happen:

```ts
openMetrics.track("subscription.renewed", { plan: "pro" }, {
  revenue: { amount: "49.99", currency: "EUR" },
  visitor: { ip: request.ip, userAgent: request.headers["user-agent"] },
});

openMetrics.pageview("https://shop.example.com/checkout", { visitor, referrer });
```

`track(name, properties?, options?)` buffers the event and returns its `event_id`. Names and properties follow the same rules as in the browser (1–120 characters from `A–Z a–z 0–9 _ . : -`; properties nested up to three levels, at most 50 per event). The options are:

| Option | |
| --- | --- |
| `visitor` | `{ ip, userAgent }` of the end user the event is about, not of your server or a proxy. Ingest uses them, like a browser's, to compute that day's anonymous visitor, so the event joins the visitor's pageviews; they are never stored. Without them, ingest uses your server's address, so all such events of a day count as one visitor. |
| `url`, `referrer` | Absolute URLs of the page and of the page before it. `pageview(url, options?)` sets `url`. |
| `timestamp` | A `Date` or RFC 3339 string; defaults to the time of the call. Ingest accepts 7 days back to 5 minutes ahead. |
| `revenue` | `{ amount, currency }`; a string amount keeps the exact value. |
| `schemaVersion` | The version of the event's schema in the website's schema registry. |

Before the process stops, send what is buffered:

```ts
process.on("SIGTERM", async () => {
  await openMetrics.shutdown(); // waits up to 10 seconds; shutdown(ms) sets another limit
  process.exit(0);
});
```

A script that simply ends needs nothing: the client sends what is left when Node's event loop empties (`beforeExit`). `beforeExit` does not run on `process.exit()` or on signals, so call `shutdown()` there. `flush()` sends what is buffered now and resolves when the buffer is empty.

## Delivery

- **Batches:** up to `batchSize` events (default 100, the most ingest takes) per request, and never a body over 512 KiB. A batch is sent when it is full, every `flushInterval` (default 5000 ms), on `flush()` and on `shutdown()`.
- **Retries:** after a network error or timeout (`timeout`, default 10000 ms), a `5xx` or a `429`, the same request is sent again, up to `maxRetries` times (default 5). The wait doubles from `minRetryDelay` (default 500 ms) up to `maxRetryDelay` (default 30000 ms), with jitter between half and all of it, and is never shorter than `Retry-After`. When `Retry-After` is longer than `maxRetryDelay`, for example because the plan's event quota is used up until the next billing period, the events are dropped as `delivery_failed` instead of being held.
- **No retries** for any other `4xx`: the request or the event is wrong, and sending it again cannot help. A `413` is sent again as two smaller requests. When ingest accepts a batch but refuses some of its events, only those are dropped, each with its reason code.
- **Duplicates:** an event keeps its `event_id` on every retry. If ingest stored a batch but its answer was lost, the retry is acknowledged without storing the events again, and reports count each `event_id` once.
- **Bounded buffer:** at most `maxBufferSize` events (default 1000) wait, besides the batch being sent. When it is full, the oldest event is dropped for the new one.
- **At least once while the process runs:** events in memory are lost if the process is killed or crashes. There is no disk spool.

## Dropped events and metrics

Every event that is not delivered goes to `onDrop` with the reason:

```ts
const openMetrics = new OpenMetrics({
  // …
  onDrop: (events, reason) => logger.warn({ reason, count: events.length, codes: events.map((e) => e.code) }, "Open Metrics dropped events"),
});
```

| Reason | |
| --- | --- |
| `buffer_full` | The buffer was full, so the oldest event made room for a new one. |
| `rejected` | Ingest refused the request or the event (`4xx` other than `429`); `code` is the reason code, for example `invalid_key` or `invalid_event_name`. |
| `delivery_failed` | Not delivered after `maxRetries` retries, or `Retry-After` was longer than `maxRetryDelay`. |
| `shutdown` | `shutdown()` ran out of time first. |
| `closed` | Tracked after `shutdown()` was called. |

`metrics()` returns counters for your own metrics: `buffered`, `accepted`, `warned` (accepted but changed, for example a truncated value), `retries`, and `dropped` by reason.
