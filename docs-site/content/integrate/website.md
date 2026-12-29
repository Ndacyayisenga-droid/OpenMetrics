# Add the script to your website

The tracking script works on any website: plain HTML, WordPress themes, Shopify themes, static site generators, or
anything else that lets you edit the page's `<head>`.

## 1. Copy your snippet {#snippet}

In the app, open **API & SDKs** (or the setup after you add a website). Copy the snippet. It already contains your
website's key and the right addresses:

```html
<script defer
  src="https://staging.open-metrics.com/s/om.<version>.js"
  integrity="sha384-…"
  crossorigin="anonymous"
  data-key="om_pk_YOUR_KEY"
  data-api="https://api.staging.open-metrics.com"></script>
```

## 2. Paste it into every page

Put it inside `<head>`, on every page you want to count. Most websites have one shared layout or template file: paste
it there once.

That's it. Each page you open now sends a pageview.

## What the parts mean

| Part | What it does |
| --- | --- |
| `defer` | Loads the script without slowing down your page. |
| `src` | One fixed version of the script. Versions never change, so browsers cache it for a year. |
| `integrity` + `crossorigin` | The browser only runs the script if it is exactly that version. Keep both as they are. |
| `data-key` | Your website's public tracking key (`om_pk_…`). **Required.** |
| `data-api` | Where events are sent. Without it, the script sends them to the address it was loaded from. |

When a new version of the script comes out, the app shows a new snippet. The one you installed keeps working, so you
can update whenever you like.

## Single-page apps {#single-page-apps}

Nothing extra to do. The script counts a pageview each time your app changes the page (with `history.pushState`) and
when the visitor goes back or forward. A `history.replaceState` counts only when the path changes, because apps also
use it to keep filters or the scroll position in the address. Changes of only the `#hash` are not counted, and the
same page is never counted twice in a row.

## If your website has a Content Security Policy {#content-security-policy}

Allow the script's address in `script-src` and the events address in `connect-src`:

```text
script-src 'self' https://staging.open-metrics.com;
connect-src 'self' https://api.staging.open-metrics.com;
```

## Next steps

- [Track custom events](../track/custom-events.md) such as sign-ups and clicks
- [Turn on automatic events](../track/automatic-events.md) for outbound links, downloads and scroll depth
- [Avoid ad blockers](proxy.md) with a first-party proxy
