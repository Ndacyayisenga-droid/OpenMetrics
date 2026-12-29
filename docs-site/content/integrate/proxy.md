# Avoid ad blockers with a proxy

Some ad blockers block requests to analytics services. If the script and its events go through **your own domain**,
they are part of your website and far fewer visitors block them. Nothing about what is collected changes.

## How it works

```text
Browser  ──►  your-site.com/m/…  ──►  Open Metrics
              (your proxy)
```

Your proxy forwards two kinds of requests:

| Path on your site | Forwards to |
| --- | --- |
| `/m/s/…` | The script files |
| `/m/t/v1/events` | The tracking endpoint |

## Set it up

1. **Use the proxy snippet.** It is your normal snippet with `src` and `data-api` on your own domain, under `/m`:

    ```html
    <script defer
      src="/m/s/om.<version>.js"
      integrity="sha384-…"
      crossorigin="anonymous"
      data-key="om_pk_YOUR_KEY"
      data-api="/m"></script>
    ```

    Copy it ready-made from the app's **API & SDKs** page, tab **Through a proxy**: it has your key, `<version>` and
    `integrity`. If `/m` is already taken on your website, choose another prefix and use it in the snippet and the
    proxy alike.

2. **Create a proxy key.** On **API & SDKs**, an owner or admin creates an API key with **Send events**
   (`events:write`). Keep the secret (`om_sk_…`) on the proxy only, for example in the environment variable
   `OPEN_METRICS_PROXY_KEY`. It tells Open Metrics that the visitor's address the proxy forwards can be trusted, and
   it is never sent to the browser.
3. **Forward the requests**, adding two headers:
    - `X-OM-Proxy-Key`: the proxy key,
    - `X-OM-Client-IP`: the visitor's IP address.

    Also pass on the browser's `User-Agent`, `Origin` and `Referer`. Don't forward your website's cookies.

For the npm packages, set `api` to your proxy's path, for example `api="/m"`.

## Examples

=== "Next.js"

    A rewrite serves the script. A route handler forwards events, because a rewrite can't add the headers.

    ```ts title="next.config.ts"
    import type { NextConfig } from "next";

    const config: NextConfig = {
      async rewrites() {
        return [{ source: "/m/s/:file", destination: "https://staging.open-metrics.com/s/:file" }];
      },
    };

    export default config;
    ```

    ```ts title="app/m/t/v1/events/route.ts"
    const INGEST = "https://api.staging.open-metrics.com/t/v1/events";

    // Headers of the answer that the script and the debug build read.
    const ANSWER_HEADERS = ["content-type", "retry-after", "ratelimit-limit", "ratelimit-remaining", "ratelimit-reset", "x-request-id"];

    export async function POST(request: Request) {
      const headers = new Headers({
        "Content-Type": request.headers.get("content-type") ?? "text/plain",
        "X-OM-Proxy-Key": process.env.OPEN_METRICS_PROXY_KEY!,
        // The visitor's address as your host states it: x-real-ip on Vercel; behind your own proxy, the header it sets.
        "X-OM-Client-IP": request.headers.get("x-real-ip") ?? "",
      });
      // dnt and sec-gpc: a website that honours Do-Not-Track and Global Privacy Control drops events that carry them.
      for (const name of ["user-agent", "origin", "referer", "dnt", "sec-gpc"]) {
        const value = request.headers.get(name);
        if (value) headers.set(name, value);
      }
      const answer = await fetch(INGEST + new URL(request.url).search, {
        method: "POST",
        headers,
        body: await request.arrayBuffer(),
      });
      const forwarded = new Headers();
      for (const name of ANSWER_HEADERS) {
        const value = answer.headers.get(name);
        if (value) forwarded.set(name, value);
      }
      return new Response(answer.body, { status: answer.status, headers: forwarded });
    }
    ```

=== "Nginx"

    `$remote_addr` is the visitor when Nginx receives the connection from the browser. Behind a load balancer, set it
    from the balancer's header with the `realip` module first. Replace `om_sk_…` with the proxy key, and keep the file
    readable only by Nginx.

    ```nginx
    # In the server block of your website
    location /m/s/ {
        proxy_pass https://staging.open-metrics.com/s/;
        proxy_set_header Host staging.open-metrics.com;
        proxy_set_header Cookie "";
        proxy_ssl_server_name on;
    }

    location = /m/t/v1/events {
        proxy_pass https://api.staging.open-metrics.com/t/v1/events;
        proxy_set_header Host api.staging.open-metrics.com;
        proxy_set_header Cookie "";
        proxy_set_header X-OM-Client-IP $remote_addr;
        proxy_set_header X-OM-Proxy-Key "om_sk_…";
        proxy_ssl_server_name on;
    }
    ```

=== "Cloudflare"

    A Worker on your website's route forwards both. Store the proxy key as a secret of the Worker with
    `wrangler secret put OPEN_METRICS_PROXY_KEY`.

    ```js
    // A Worker on the route www.example.com/m/*, with the secret OPEN_METRICS_PROXY_KEY
    export default {
      async fetch(request, env) {
        const url = new URL(request.url);
        if (url.pathname.startsWith("/m/s/") && request.method === "GET") {
          return fetch("https://staging.open-metrics.com/s/" + url.pathname.slice(5));
        }
        if (url.pathname === "/m/t/v1/events" && request.method === "POST") {
          const headers = new Headers(request.headers);
          headers.delete("Cookie");
          headers.set("X-OM-Proxy-Key", env.OPEN_METRICS_PROXY_KEY);
          headers.set("X-OM-Client-IP", request.headers.get("CF-Connecting-IP") ?? "");
          return fetch("https://api.staging.open-metrics.com/t/v1/events" + url.search, { method: "POST", headers, body: request.body });
        }
        return new Response("Not found", { status: 404 });
      },
    };
    ```

!!! warning "Why the key matters"
    A proxy without the key still works, but Open Metrics then sees your proxy's address for every visitor: everyone
    counts as one visitor, appears to come from your proxy's country, and shares one limit of requests per visitor.
    With the key, that limit applies to each visitor, and the limit of the website's tracking key to all of them
    together.

## Check it {#check}

Use the [debug build](../developers/debugging.md), with `/m/s/` in front of its file name: the browser console shows
each event sent to `/m/t/v1/events` and the answer. The Event Explorer then lists the events.

| Answer | Meaning |
| --- | --- |
| `401 invalid_key` | The proxy key is unknown, revoked, or belongs to another organization than the website's tracking key. A revoked key stops working within a minute. |
| `403 insufficient_scope` | The proxy key doesn't have **Send events** (`events:write`). |
| `403 origin_not_allowed` | The proxy didn't forward the browser's `Origin`, or your domain isn't one of the website's domains. |
