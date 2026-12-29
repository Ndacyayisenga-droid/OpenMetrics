# Send events from your server

Some things happen on your server, not in the browser: a subscription renews, a payment succeeds, a background job
finishes. Send those with the Node.js package.

## 1. Create a secret API key

In the app, an owner or admin opens **API & SDKs** and creates an API key with the permission **Send events**
(`events:write`). Copy the secret (`om_sk_…`): it is shown only once.

!!! danger "Keep it secret"
    Store the key in your server's environment, for example `OPENMETRICS_API_KEY`. Never put it in a web page, a
    mobile app or a code repository.

## 2. Install and set up

```sh
npm install @openmetrics/node
```

Needs Node.js 18 or later. Create one client when your server starts:

```ts
import { OpenMetrics } from "@openmetrics/node";

const openMetrics = new OpenMetrics({
  apiKey: process.env.OPENMETRICS_API_KEY,   // om_sk_…, secret
  trackingKey: "om_pk_YOUR_KEY",            // which website
  api: "https://api.staging.open-metrics.com",
});
```

## 3. Track events

```ts
openMetrics.track("subscription.renewed", { plan: "pro" }, {
  revenue: { amount: "49.99", currency: "EUR" },
  visitor: { ip: request.ip, userAgent: request.headers["user-agent"] },
});
```

!!! tip "Pass the visitor"
    `visitor` should be the IP address and browser (`User-Agent`) of the person the event is about, not your server's.
    Then the event counts for the same visitor as their pageviews. Both are only used to compute the daily visitor
    hash and are never stored. Without them, all your server's events of a day count as one visitor.

## 4. Send what's left before the process stops

```ts
process.on("SIGTERM", async () => {
  await openMetrics.shutdown();   // waits up to 10 seconds
  process.exit(0);
});
```

A script that simply ends needs nothing: the client sends what is left on its own.

## How delivery works

- Events are sent in **batches**, every 5 seconds or when 100 are waiting.
- If Open Metrics can't be reached, answers with a `5xx` error or asks to slow down (`429`), the batch is **retried**
  with growing pauses, never sooner than its `Retry-After` header says. Each event keeps its ID, so a retried event is
  still counted once.
- Events that Open Metrics refuses as wrong (any other `4xx`) are **not sent again**.
- Up to 1,000 events wait in memory. When that is full, the oldest one is dropped to make room. If the process
  crashes, events still in memory are lost.
- Use `onDrop` to log events that could not be delivered and why, and `metrics()` for counters.
