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

1. **Get the proxy snippet.** In the app, open the documentation page **First-party proxy** (`/docs/proxy`). It shows
   the snippet and ready-made setups with your addresses filled in.
2. **Create a proxy key.** On **API & SDKs**, create an API key with **Send events** (`events:write`). Keep it on the
   proxy only.
3. **Forward the requests**, adding two headers:
    - `X-OM-Proxy-Key`: the proxy key,
    - `X-OM-Client-IP`: the visitor's IP address.

    Also pass on the browser's `User-Agent`, `Origin` and `Referer`. Don't forward your website's cookies.

The app's proxy page has copy-and-paste setups for **Next.js**, **Nginx** and **Cloudflare Workers**.

For the npm packages, set `api` to your proxy's path, for example `api="/m"`.

!!! warning "Why the key matters"
    Without the proxy key, Open Metrics sees your proxy's address for every visitor: everyone counts as one visitor
    and appears to come from your proxy's country.

## Check it

Use the [debug build](../developers/debugging.md): the browser console shows each event sent to `/m/t/v1/events` and
the answer.
