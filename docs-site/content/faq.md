# FAQ and troubleshooting

## Nothing shows up

Work through these in order:

1. **Is the snippet on the page?** Open your page, view its source, and look for `data-key="om_pk_`.
2. **Is the domain allowed?** The page's domain must be one of the website's domains. `www.example.com` and
   `example.com` are different: add both if you use both. For your own computer, add `localhost`.
3. **Is the key current?** If the key was rotated, copy the new snippet from the app.
4. **Look at the browser console.** The script prints warnings there. The [debug build](developers/debugging.md)
   shows exactly what Open Metrics answered.
5. **Check the Event Explorer**, tab **Rejected**, for events that were refused and why.

## Do I need a cookie banner?

Open Metrics sets no cookies and stores nothing on the visitor's device. Whether you need consent or must mention
Open Metrics in your privacy policy depends on the law that applies to you. See [Privacy](privacy.md).

## Why are my numbers lower than in another tool?

Some visitors block analytics with ad blockers, or close the tab before the script runs. A
[first-party proxy](integrate/proxy.md) avoids many ad blockers. Bots are also left out.

## Why are my visitor numbers higher than "unique visitors" elsewhere?

Open Metrics counts visitors per day and adds the days up, because it doesn't follow people across days. See
[Metrics explained](use/metrics.md#why-visitors-and-not-unique-visitors).

## Will the script slow down my website?

No. It is under 2 KB, loads with `defer`, and sends events in the background.

## Can I use it on several websites?

Yes. Add each website in the app; each gets its own tracking key and its own dashboard.

## How do I keep test traffic out of my numbers?

Use a separate [environment](integrate/environments.md) with its own key on your staging or development site.

## Is Open Metrics open source?

Yes. The code is on [GitHub](https://github.com/Ndacyayisenga-droid/OpenMetrics) under the Eclipse Public License 2.0.
