# @openmetrics/tracker

The browser tracking script (docs/ARCHITECTURE.md sections 7.1, 7.2 and 7.5, feature T1). It sends a pageview when the page loads and on every single-page-app navigation, and custom events with typed properties and revenue, with no cookies and no device storage. It reads one local storage key, `openmetrics_ignore`, which stops it in a browser where the site owner or the site set it.

## Install

```html
<script defer src="https://…/s/om.<hash>.js" integrity="sha384-…" crossorigin="anonymous" data-key="om_pk_…"></script>
```

Copy the snippet from onboarding or the site's settings, which fill in the latest release and the key.

### With npm

For websites that bundle their JavaScript (React and Next.js have their own packages: [`@openmetrics/react`](../sdk-react), [`@openmetrics/next`](../sdk-next)):

```sh
npm install @openmetrics/tracker
```

```js
import { init, track } from "@openmetrics/tracker";

init({ key: "om_pk_…", api: "https://…" });
track("signup", { plan: "pro" });
```

`init` takes the script tag's settings (`key`, `api`, and the opt-ins `outbound`, `downloads` as `true` or a list, `notFound`, `scroll`) and `debug`, which prints what the debug build prints. It starts one tracker per page: later calls return `false` and change nothing. Calls of `track` before `init` are queued (up to 100) and sent after the first pageview. `pageview()` sends a pageview for a router that changes the URL without the History API, and `initialized()` tells whether `init` ran. On the server (no `window`) every function does nothing, so the module can be imported during server rendering. The package is the module `dist/lib/lib.js` (ES2017, with the debug code) and its types; `pnpm build` writes it.

## Releases

`releases/` holds every build a snippet may point at, named by its content (`om.<first 16 hex digits of the SHA-256>.js`); `releases/latest.json` names the one new snippets get, with its Subresource Integrity value. Releases are never changed or removed, because installed snippets pin them. The web app serves them at `/s/` and a CDN may pull them from there (docs/production.md, "Tracker CDN").

- `pnpm --filter @openmetrics/tracker release` builds the script and its debug build and, if they are new, adds them as a release and makes them the latest. Run it after changing the source, and commit `releases/`.
- `pnpm --filter @openmetrics/tracker release:check` fails when the build is not the latest release (CI's web job).

| Attribute | Required | Meaning |
| --- | --- | --- |
| `data-key` | Yes | The site's public tracking key, from the site's settings page. Without it the script sends nothing and logs a warning |
| `data-api` | No | Base URL of the ingest API. Events go to `<data-api>/t/v1/events`. Defaults to the origin the script is loaded from |
| `data-outbound` | No | Opt-in. Sends `outbound_link` for clicks (and middle clicks) on links to another host, with the property `url`: the link's origin and path, without query or hash |
| `data-downloads` | No | Opt-in. Sends `file_download` for clicks on links to files, with `url` as above. Without a value: the extensions of `DOWNLOADS` in `src/tracker.ts`; with a value, only those (`"pdf,zip,csv"`). A file on another host is a download, not an outbound link |
| `data-404` | No | Opt-in. Sends `404` with the property `path` after the first pageview when the browser reports the page's status as 404 (`PerformanceNavigationTiming.responseStatus`: Chromium and Firefox, not Safari) |
| `data-scroll` | No | Opt-in. Sends `scroll_depth` with the property `depth` (25, 50, 75 or 100, the deepest quarter of the page seen) when the visitor leaves a page they scrolled: page hidden or closed, or a single-page-app navigation. Once per page and depth; nothing below a quarter or without scrolling |
| `data-dnt` | No | Sends nothing from a browser with Do-Not-Track (`navigator.doNotTrack == "1"`) or Global Privacy Control (`navigator.globalPrivacyControl`) on. The snippet has it when the site honours the signals (site setting `respect_dnt`, off by default), which also makes ingest drop requests with the `DNT: 1` or `Sec-GPC: 1` header. With the npm package: `init({ dnt: true })` |

The opt-in events are custom events with names the script sets. Like every event other than a pageview they are engagement events (docs/ARCHITECTURE.md section 6.4): a visit with one is not a bounce, and a `scroll_depth` sent on leaving makes the visit longer.

## Custom events

```js
openmetrics.track("signup");
openmetrics.track("purchase", { plan: "pro", items: 3, cart: { coupon: "WINTER" }, tags: ["gift"] }, {
  revenue: { amount: "49.99", currency: "EUR" },
});
```

`track(name, properties?, options?)` sends one event with the current page's URL and returns `true`.

| Argument | Rules (section 7.2) |
| --- | --- |
| `name` | 1–120 characters from `A–Z a–z 0–9 _ . : -`. `pageview` is reserved for the script's own pageviews |
| `properties` | An object. Values are strings, numbers, booleans, `null`, arrays of up to 50 values of one type (strings, numbers or booleans), or objects nested up to 3 levels (`cart.items.count`). Names are 1–64 characters, starting with a letter or `_`, then letters, digits and `_`. At most 50 properties per event after objects are flattened to dotted paths. Strings over 1,024 characters are cut by the server. Properties set to `undefined` are left out. Send dates as ISO strings |
| `options.revenue` | `{ amount, currency }`. `amount` is a decimal string (keeps the exact value) or a number, with at most 4 decimal places; negative for refunds. `currency` is an upper-case ISO 4217 code |

The script checks for obvious mistakes: an empty, reserved or malformed name, properties that are not an object, and a revenue without a valid amount or an upper-case currency. For those it sends nothing, logs a warning (`Open Metrics: event "…" not sent: …`) and returns `false`. Everything else is checked by the server, which rejects an event with a reason code (`contracts/reason-codes.md`). The TypeScript types (`Properties`, `Revenue` in `src/tracker.ts`) also reject a fourth level of objects and arrays of mixed or non-scalar values at compile time.

### Calls before the script has loaded

The script is loaded with `defer`, so `window.openmetrics` exists only after the page is parsed. To call `track` earlier, define this stub before any call; the script sends the queued calls, in order, after the first pageview:

```html
<script>
  window.openmetrics = window.openmetrics || { q: [], track: function () { this.q.push([].slice.call(arguments)); return true; } };
</script>
```

## What it sends

One request per event to `POST /t/v1/events?key=<data-key>`, with the body of [`contracts/tracking-protocol.schema.json`](../../contracts/tracking-protocol.schema.json):

```json
{ "events": [{ "event_id": "0193b9e2-…", "name": "pageview", "url": "https://shop.example.com/pricing", "referrer": "https://www.example.org/" }] }
```

- `event_id` is a UUIDv7 created with the event and reused on every retry, so the server can drop duplicates (section 7.4).
- `url` is `location.href`. `referrer` is `document.referrer` for the first pageview and the previous page for later ones; it is left out when empty.
- Custom events carry `url` (the page they happened on), `properties` and `revenue` when given, and no `referrer`.
- The body is a string, which browsers send as `text/plain`. The request stays a CORS "simple request", so the browser sends no preflight. No timestamp is sent: ingest uses the time it receives the event.
- `fetch` uses `credentials: "omit"`, so no cookies are sent.
- Ingest accepts the events only from the site's allowed hostnames: the page's origin (`403 origin_not_allowed`) and each event's `url` (`hostname_not_allowed`) must match one exactly, so add `www.` hostnames separately. To try the script on your machine, add `localhost` to the site.

## Leaving out a browser: own visits and opt-out

While the browser's local storage holds a non-empty `openmetrics_ignore` for the site, the script sends nothing: no pageviews, no custom events, no beacons. It checks before every send, so setting or removing the key applies at once, also in the same visit. The script only reads the key and never writes it.

- **Your own visits:** open your website, open the browser's developer console and run `localStorage.setItem("openmetrics_ignore", "1")`. Do this once per browser and website (`www.` counts separately). Run `localStorage.removeItem("openmetrics_ignore")` to be counted again. Settings → Privacy in the app shows both lines.
- **Visitor opt-out:** a button on your privacy page that runs the same line stops tracking in the visitor's browser:

```html
<button type="button" onclick="localStorage.setItem('openmetrics_ignore', '1'); this.textContent = 'You are opted out';">
  Opt out of analytics
</button>
```

A site can also honour the browser signals Do-Not-Track and Global Privacy Control: see `data-dnt` above.

Clearing the site's data in the browser removes the key. If the browser blocks local storage for the page, the key cannot be set and the script keeps sending. The debug build logs every event it does not send because of the key. Excluding pages and IP ranges, such as an office network, is a site setting that ingest applies (feature T10).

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

## Debug build

Every release has a debug build, `om.debug.<hash>.js` (`latest.json` names it under `debug`, with its integrity value), which prints to the browser console, each line starting with `Open Metrics:`:

- its key and where events go, once;
- every event it sends, with fetch (and which retry) or with sendBeacon, whose answer cannot be read;
- ingest's answer: `accepted (202)`, each warning, each rejected event, and each refused request, with the reason code, the field (`pointer`) and the detail of ingest's answer, so the console shows the same codes as the API;
- events that got no answer (a network error or an ad blocker) and when they are sent again.

```text
Open Metrics: sending "signup" [{…}]
Open Metrics: "signup" rejected (422): schema_violation at /events/0/properties/plan: …
```

To debug a website, swap the snippet's `src` and `integrity` for the debug build's (the web app's API & SDKs page shows the snippet, tab "Debug build"), and put the regular snippet back afterwards. The debug code is compiled in only when `DEBUG` is true (`src/env.d.ts`): esbuild replaces it with a constant, so `dist/om.js` contains none of it, which the build checks. The debug build has its own budget of 4096 bytes gzipped.

## Size budget

`pnpm build` writes `dist/om.js` (a minified IIFE), `dist/om.debug.js` and `dist/size.json`, and **fails when the script is over 2048 bytes gzipped** (the debug build: 4096). CI runs it in the web job's build step, which prints the size.

## Development

| Command | What it does |
| --- | --- |
| `pnpm build` | Builds `dist/om.js` with esbuild and checks the size budget |
| `pnpm test` | Unit tests in jsdom: pageviews, SPA navigation, custom events and their checks, the opt-ins, retries, beacons, the script tag and `window.openmetrics`. Every body sent is checked against the tracking protocol schema |
| `pnpm typecheck` | TypeScript |

`createTracker` from `src/tracker.ts` is exported for tests and for the SDKs of later phases; `src/index.ts` is the script's entry and `src/debug.ts` the debug build's console output. The tests run the regular build's code; a test sets `globalThis.DEBUG` to run the debug build's (`test/debug.test.ts`).
