# @openmetrics/next

Next.js integration for [Open Metrics](https://github.com/Ndacyayisenga-droid/OpenMetrics), the privacy-friendly analytics without cookies or device storage: one component for the App Router and the Pages Router.

## Install

```sh
npm install @openmetrics/next
```

## App Router

Add the component to the root layout's body, with the site's public tracking key (`om_pk_…`, from the site's settings) and the address of the ingest API (the snippet's `data-api`):

```tsx
// app/layout.tsx
import { OpenMetrics } from "@openmetrics/next";

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>
        {children}
        <OpenMetrics trackingKey="om_pk_…" api="https://…" />
      </body>
    </html>
  );
}
```

## Pages Router

```tsx
// pages/_app.tsx
import type { AppProps } from "next/app";
import { OpenMetrics } from "@openmetrics/next";

export default function App({ Component, pageProps }: AppProps) {
  return (
    <>
      <Component {...pageProps} />
      <OpenMetrics trackingKey="om_pk_…" api="https://…" />
    </>
  );
}
```

The component renders nothing. It starts the tracker in the browser and sends a pageview for the first page and for every route change (path or query; not the hash). A page is never counted twice. Its props are those of [`@openmetrics/react`](../sdk-react)'s provider: `trackingKey`, `api`, `outbound`, `downloads`, `notFound`, `scroll` and `debug`, read once. To keep the key out of the code, use an environment variable: `trackingKey={process.env.NEXT_PUBLIC_OPEN_METRICS_KEY!}`. The key is public; it only sends events.

## Custom events

In client components:

```tsx
"use client";
import { track } from "@openmetrics/next";

export function SignupButton() {
  return <button onClick={() => track("signup", { plan: "pro" })}>Sign up</button>;
}
```

`useTrack()` returns the same function. The rules for names, properties and revenue are those of [`@openmetrics/tracker`](../tracker#custom-events).

## Ad blockers

To serve the script's requests from your own domain, see the first-party proxy guide (`/docs/proxy` in the Open Metrics app) and set `api` to the proxy's path, for example `api="/m"`.
