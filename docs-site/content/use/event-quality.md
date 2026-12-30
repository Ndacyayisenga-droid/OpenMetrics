# Event quality

Good decisions need clean data. Open Metrics checks every event as it arrives and tells you exactly what was wrong
with the ones it refused.

## Event Explorer

The **Event Explorer** lists every event as it arrives: its name, page, properties, and what Open Metrics added
(country, device, browser). Open an event to see all its details.

Narrow the list with filters, which apply to the stored events and to the new ones that stream in:

| Filter | Matches |
| --- | --- |
| **Event name** | Events with this name. |
| **Page path contains** | Events whose page path contains the text, ignoring case, for example `/pricing`. |
| **Country** | Events from this country, as a two-letter code such as `DE`. |
| **Property** | Events with a property of this value, written `name:value`, for example `plan:pro`. Numbers and `true` or `false` match number and yes/no properties; a value also matches a list that contains it. |
| **Received in** | The last hour, the last 24 hours or the last 7 days. |

With several filters an event must match all of them. The search box searches only the events already loaded.

The **Rejected** tab lists the events that were refused, each with a **reason code**, the field that was wrong, and a
plain explanation. New ones appear within about 10 seconds while the page is open. For example:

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

## Unusual traffic

The dashboard and the **Data quality** page flag the days of the last 30 on which an environment received far more
events than usual: at least three times its usual events, and at least 100 more. Bots are not counted. The usual
events of a day are the higher of two medians: the median of the 28 days before it, and the median of the same weekday
in the 4 weeks before it. So steady growth and a busy day of the week, such as Saturdays for a shop, do not raise
flags. A day is only judged once 7 of the 28 days before it have events.

Each flag shows the day's events, its usual events and the hour (in the website's timezone) that most of them arrived
in. If they were not real visits, for example a load test or a bot that was not recognized, choose
**Delete this day's events**. After you confirm, every event the environment received that day disappears from your
reports within a minute and is deleted for good by the daily deletion run. This cannot be undone. Only owners and
admins can delete data.

## Duplicates

Every event carries an ID. If the same event arrives twice, for example after a network retry, it is counted once.
