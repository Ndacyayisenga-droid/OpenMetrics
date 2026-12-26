# Event quality

Good decisions need clean data. Open Metrics checks every event as it arrives and tells you exactly what was wrong
with the ones it refused.

## Event Explorer

The **Event Explorer** lists every event as it arrives: its name, page, properties, and what Open Metrics added
(country, device, browser). Search and filter by event name, time and website, and open an event to see all its
details.

The **Rejected** tab lists the events that were refused, each with a **reason code**, the field that was wrong, and a
plain explanation. For example:

```text
schema_violation at /events/0/properties/plan:
The property plan has a value that schema version 1 does not allow.
```

The same code appears in the API's answer, the browser console of the [debug build](../developers/debugging.md) and
the [CLI](../developers/cli.md), so you can follow one problem everywhere.

## Event schemas

An **event schema** describes what an event should look like: which properties it has, their types, which are
required, and which values are allowed. For example, `signup` must have a `plan` that is `free` or `pro`.

Create schemas on the **Event Schemas** page. Then choose, **per environment**, how strictly events are checked:

| Mode | What happens to an event that doesn't match |
| --- | --- |
| **Off** | Not checked. |
| **Warn** | Stored, and marked with a warning. |
| **Enforce** | Refused, with a reason. Events with a name that has no schema are refused too. |

A good way to start: **Warn** in production and **Enforce** on staging. Fix what the warnings show, then switch
production to **Enforce**.

!!! tip "Check events before you ship"
    The [CLI](../developers/cli.md) checks example events against your schemas in CI, and writes TypeScript types, so
    a wrong property becomes a type error in your editor.

## Data quality

The **Data quality** page shows, per event name, how many events were refused, warned about, or sent twice, in the
selected environment. Click through to the Event Explorer to see them.

## Duplicates

Every event carries an ID. If the same event arrives twice, for example after a network retry, it is counted once.
