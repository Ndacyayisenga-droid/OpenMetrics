# @openmetrics/react

React bindings for [Open Metrics](https://github.com/Ndacyayisenga-droid/OpenMetrics), the privacy-friendly analytics without cookies or device storage. A provider starts the tracker once per page; a hook sends custom events. For Next.js, use [`@openmetrics/next`](../sdk-next).

## Install

```sh
npm install @openmetrics/react
```

## Use

Put the provider once near the root of the app, with the site's public tracking key (`om_pk_…`, from the site's settings) and the address of the ingest API (the snippet's `data-api`):

```tsx
import { OpenMetricsProvider } from "@openmetrics/react";

createRoot(document.getElementById("root")!).render(
  <OpenMetricsProvider trackingKey="om_pk_…" api="https://…">
    <App />
  </OpenMetricsProvider>,
);
```

It sends a pageview when it mounts, then one for every navigation through the History API (React Router, TanStack Router and others), as the tracking script does. Its props are the tracker's settings: `trackingKey` (the tracker's `key`; React keeps the prop name `key` for itself), `api`, and the opt-ins `outbound`, `downloads` (`true` or a list of extensions), `notFound`, `scroll` and `debug`. They are read once.

### Custom events

```tsx
import { useTrack } from "@openmetrics/react";

function Checkout() {
  const track = useTrack();
  return (
    <button onClick={() => track("purchase", { plan: "pro" }, { revenue: { amount: "49.99", currency: "EUR" } })}>
      Buy
    </button>
  );
}
```

`track(name, properties?, options?)` follows the rules of [`@openmetrics/tracker`](../tracker#custom-events). Calls made before the provider has mounted (a child's effect runs before its parent's) are queued and sent after the first pageview.

### Without a provider

`useOpenMetrics({ key, api, … })` in the root component starts the tracker the same way. `track`, `pageview` and `initialized` are also exported as plain functions.

## Behaviour

- One tracker per page: React strict mode, remounts and a second provider do not count a visit twice.
- Rendering on the server sends nothing; the tracker starts in the browser after hydration.
- `debug` prints every send, ingest's answer with its reason codes, and retries to the console. Leave it off in production.
- Do not also add the tracking script tag to the page, or visits are counted twice (the tracker warns about it).
