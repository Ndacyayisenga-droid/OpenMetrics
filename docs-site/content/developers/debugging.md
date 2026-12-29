# Debugging

## The debug build {#debug}

Every version of the script has a **debug build** that prints what it does to the browser console: every event it
sends, what Open Metrics answered, and each retry. A refused event is printed with the same reason code, field and
detail as the API's answer, which the [Event Explorer](../use/event-quality.md#event-explorer) also lists under
**Rejected**.

```text
Open Metrics: debug build, key om_pk_YOUR_KEY, events go to https://…/t/v1/events
Open Metrics: sending "pageview" [{…}]
Open Metrics: "pageview" accepted (202)
Open Metrics: sending "signup" [{…}]
Open Metrics: "signup" rejected (422): schema_violation at /events/0/properties/plan: …
```

To use it, copy the snippet in the app's **API & SDKs** page, tab **Debug build** (it carries your key), and use it in
place of your normal snippet. It differs from the normal snippet only in `src` and
`integrity`:

```html
<script defer
  src="https://staging.open-metrics.com/s/om.debug.<version>.js"
  integrity="sha384-…"
  crossorigin="anonymous"
  data-key="om_pk_YOUR_KEY"
  data-api="https://api.staging.open-metrics.com"></script>
```

The debug build is larger and prints a lot, so put the normal snippet back before you publish. Events sent with
`sendBeacon` when a page closes are printed too, but their answer can't be read.

With a package, set the option `debug` to `true` instead.

## The Playground

The **Playground** page in the app lets you write an event, send it through the real pipeline, and see the answer,
together with the code that sends it. A quick way to test an event before you add it to your website.

## Common answers

| Answer | Meaning | Fix |
| --- | --- | --- |
| `202` accepted | All good. | |
| `403 origin_not_allowed` | The page's domain is not one of the website's domains. | Add the domain (and `www.`) in the website's settings. |
| `401 invalid_key` | The key is unknown or was rotated. | Copy the current snippet from the app. |
| `422 schema_violation` | The event doesn't match its schema. | See the field and reason in the message, or in the Event Explorer. |
| `422 unknown_event` | Enforce mode, and the event name has no schema. | Add a schema, or use Warn mode. |
| `429` | Too many events at once. | The script retries on its own. |
| `429 quota_exceeded` | The organization stayed above its plan's event allowance after the grace period. | Events are accepted again when the next month starts, or sooner with a larger plan. See [Billing & Usage](../use/billing-usage.md#when-you-reach-your-allowance). |
| `403 ingest_suspended` | Open Metrics staff suspended event collection for abuse. | The owners got a notice with the reason by email and in the app. Reply to support; collection resumes when the suspension is lifted. |
