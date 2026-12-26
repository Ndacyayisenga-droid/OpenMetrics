# React, Next.js and Vue

If your app is built with a JavaScript framework, install the package for it instead of pasting the snippet. The
packages send the same events, count every route change, start only once per page, and do nothing during server-side
rendering.

!!! warning "Use one way, not both"
    Install the package **or** add the script tag, never both. Otherwise every visit is counted twice.

You need your website's **tracking key** (`om_pk_…`) from the app's **API & SDKs** page, and the **API address**
(the snippet's `data-api`, during early access `https://api.staging.open-metrics.com`).

=== "Next.js"

    ```sh
    npm install @openmetrics/next
    ```

    **App Router:** add the component to your root layout.

    ```tsx title="app/layout.tsx"
    import { OpenMetrics } from "@openmetrics/next";

    export default function RootLayout({ children }: { children: React.ReactNode }) {
      return (
        <html lang="en">
          <body>
            {children}
            <OpenMetrics trackingKey="om_pk_YOUR_KEY" api="https://api.staging.open-metrics.com" />
          </body>
        </html>
      );
    }
    ```

    **Pages Router:** add it to `pages/_app.tsx` next to `<Component {...pageProps} />`.

    Send events from client components:

    ```tsx
    "use client";
    import { track } from "@openmetrics/next";

    export function SignupButton() {
      return <button onClick={() => track("signup", { plan: "pro" })}>Sign up</button>;
    }
    ```

    Tip: keep the key in `NEXT_PUBLIC_OPEN_METRICS_KEY`. It is public, so that is safe.

=== "React"

    ```sh
    npm install @openmetrics/react
    ```

    Wrap your app once, near the root:

    ```tsx title="main.tsx"
    import { OpenMetricsProvider } from "@openmetrics/react";

    createRoot(document.getElementById("root")!).render(
      <OpenMetricsProvider trackingKey="om_pk_YOUR_KEY" api="https://api.staging.open-metrics.com">
        <App />
      </OpenMetricsProvider>,
    );
    ```

    Send events with the hook:

    ```tsx
    import { useTrack } from "@openmetrics/react";

    function Checkout() {
      const track = useTrack();
      return <button onClick={() => track("purchase", { plan: "pro" })}>Buy</button>;
    }
    ```

    Works with React Router, TanStack Router and any router that uses the browser's history.

=== "Vue"

    ```sh
    npm install @openmetrics/vue
    ```

    Install the plugin when you create the app:

    ```ts title="main.ts"
    import { createApp } from "vue";
    import { OpenMetrics } from "@openmetrics/vue";
    import App from "./App.vue";
    import router from "./router";

    createApp(App)
      .use(router)
      .use(OpenMetrics, { trackingKey: "om_pk_YOUR_KEY", api: "https://api.staging.open-metrics.com" })
      .mount("#app");
    ```

    Send events with `useTrack`:

    ```vue
    <script setup lang="ts">
    import { useTrack } from "@openmetrics/vue";
    const track = useTrack();
    </script>

    <template>
      <button @click="track('signup', { plan: 'pro' })">Sign up</button>
    </template>
    ```

    Use Vue Router's history mode (`createWebHistory`). In hash mode every route counts as the same page.

=== "Other JavaScript"

    For any other app that bundles its JavaScript (Svelte, Angular, plain Vite and so on):

    ```sh
    npm install @openmetrics/tracker
    ```

    ```js
    import { init, track } from "@openmetrics/tracker";

    init({ key: "om_pk_YOUR_KEY", api: "https://api.staging.open-metrics.com" });

    track("signup", { plan: "pro" });
    ```

    Call `init` once, when your app starts. Calls to `track` before that are kept and sent after the first pageview.

## Options

Every package accepts the same options:

| Option | What it does |
| --- | --- |
| `trackingKey` (`key` for `@openmetrics/tracker`) | Your website's tracking key. Required. |
| `api` | Where events are sent. |
| `outbound`, `downloads`, `notFound`, `scroll` | Turn on [automatic events](../track/automatic-events.md). |
| `debug` | Print every event and the server's answer to the browser console. Leave it off in production. |
