# Debugging

## The debug build

Every version of the script has a **debug build** that prints what it does to the browser console: every event it
sends and what Open Metrics answered, including the reason when an event is refused.

```text
Open Metrics: debug build, key om_pk_YOUR_KEY, events go to https://…/t/v1/events
Open Metrics: sending "pageview" [{…}]
Open Metrics: "pageview" accepted (202)
Open Metrics: sending "signup" [{…}]
Open Metrics: "signup" rejected (422): schema_violation at /events/0/properties/plan: …
```

To use it, copy the **debug build snippet** from the installation guide in the app (**Documentation → Installation →
Debug mode**) and use it in place of your normal snippet. Put the normal snippet back when you're done.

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
