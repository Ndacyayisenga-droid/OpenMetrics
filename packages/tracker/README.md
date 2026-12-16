# @openmetrics/tracker

The browser tracking script (docs/ARCHITECTURE.md sections 7.1 and 7.5, feature T1). It sends a pageview when the page loads and on every single-page-app navigation, with no cookies and no device storage.

## Install

```html
<script defer src="https://…/om.js" data-key="om_pk_…"></script>
```

| Attribute | Required | Meaning |
| --- | --- | --- |
| `data-key` | Yes | The site's public tracking key, from the site's settings page. Without it the script sends nothing and logs a warning |
| `data-api` | No | Base URL of the ingest API. Events go to `<data-api>/t/v1/events`. Defaults to the origin the script is loaded from |

## What it sends

One request per event to `POST /t/v1/events?key=<data-key>`, with the body of [`contracts/tracking-protocol.schema.json`](../../contracts/tracking-protocol.schema.json):

```json
{ "events": [{ "event_id": "0193b9e2-…", "name": "pageview", "url": "https://shop.example.com/pricing", "referrer": "https://www.example.org/" }] }
```

- `event_id` is a UUIDv7 created with the event and reused on every retry, so the server can drop duplicates (section 7.4).
- `url` is `location.href`. `referrer` is `document.referrer` for the first pageview and the previous page for later ones; it is left out when empty.
- The body is a string, which browsers send as `text/plain`. The request stays a CORS "simple request", so the browser sends no preflight. No timestamp is sent: ingest uses the time it receives the event.
- `fetch` uses `credentials: "omit"`, so no cookies are sent.

## Single-page apps

| Change | Pageview? |
| --- | --- |
| `history.pushState`, back and forward (`popstate`) | When the path or query changes |
| `history.replaceState` | Only when the path changes: apps also use it to keep filters in the query string |
| Hash only (`#section`) | No |

## Delivery (best-effort)

- While the page is shown: `fetch(…, { keepalive: true })`. After a network error, `429` or `503` the event is sent again up to **3 times**, after 1, 2 and 4 seconds, with the same `event_id`. Other answers, including every other `4xx`, are not retried.
- When the page is hidden or closed (`visibilitychange`, `pagehide`): events still waiting for a retry, and events created while the page is hidden, go out with `navigator.sendBeacon`. A beacon's answer cannot be read, so it is never retried.
- There is no queue on the device, so events that cannot be delivered while the page is open are lost.

## Size budget

`pnpm build` writes `dist/om.js` (a minified IIFE) and `dist/size.json`, and **fails when the script is over 2048 bytes gzipped**. CI runs it in the web job's build step, which prints the size.

## Development

| Command | What it does |
| --- | --- |
| `pnpm build` | Builds `dist/om.js` with esbuild and checks the size budget |
| `pnpm test` | Unit tests in jsdom: pageviews, SPA navigation, retries, beacons, the script tag. Every body sent is checked against the tracking protocol schema |
| `pnpm typecheck` | TypeScript |

`createTracker` from `src/tracker.ts` is exported for tests and for the SDKs of later phases; `src/index.ts` is the script's entry.
