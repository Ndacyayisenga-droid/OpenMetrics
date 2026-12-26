# @openmetrics/vue

Vue plugin for [Open Metrics](https://github.com/Ndacyayisenga-droid/OpenMetrics), the privacy-friendly analytics without cookies or device storage. It starts the tracker once, which counts pageviews and Vue Router navigations; `useTrack` sends custom events.

## Install

```sh
npm install @openmetrics/vue
```

For Vue 3. The plugin does not import Vue itself, so it works with every Vue 3 version.

## Use

Install the plugin with the website's public tracking key (`om_pk_…`, from the website's settings) and the address of the ingest API (the snippet's `data-api`):

```ts
import { createApp } from "vue";
import { OpenMetrics } from "@openmetrics/vue";
import App from "./App.vue";
import router from "./router";

createApp(App)
  .use(router)
  .use(OpenMetrics, { trackingKey: "om_pk_…", api: "https://…" })
  .mount("#app");
```

It sends a pageview when the app starts, then one for every navigation through the History API, as the tracking script does: Vue Router in history mode (`createWebHistory`) needs no router hook. With hash mode (`createWebHashHistory`) the hash is not tracked, so every route counts as one page; use history mode. The options are the tracker's settings: `trackingKey` (the tracker's `key`), `api`, and the opt-ins `outbound`, `downloads` (`true` or a list of extensions), `notFound`, `scroll` and `debug`.

### Custom events

```vue
<script setup lang="ts">
import { useTrack } from "@openmetrics/vue";

const track = useTrack();
</script>

<template>
  <button @click="track('purchase', { plan: 'pro' }, { revenue: { amount: '49.99', currency: 'EUR' } })">Buy</button>
</template>
```

`track(name, properties?, options?)` follows the rules of [`@openmetrics/tracker`](../tracker#custom-events). Calls made before the plugin is installed are queued and sent after the first pageview. `track`, `pageview` and `initialized` are also exported as plain functions.

## Behaviour

- One tracker per page: installing the plugin again, also in a second app, does not count a visit twice.
- Rendering on the server (Nuxt, Vue SSR) sends nothing; the tracker starts in the browser.
- `debug` prints every send, ingest's answer with its reason codes, and retries to the console. Leave it off in production.
- Do not also add the tracking script tag to the page, or visits are counted twice (the tracker warns about it).
