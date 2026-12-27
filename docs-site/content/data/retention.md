# Retention

How long a website's data is kept. Each website has its own retention period: **24 months** by default, or **1, 3, 6
or 12 months**.

## Change it

Open **Settings → Privacy**, choose the website in the site selector, and pick a period under **Data retention**.
Owners and admins change it; other members see it.

- **Lowering** it asks first, because it deletes data: data older than the new period is hidden from every report at
  once and deleted from every table within a day.
- **Raising** it keeps only the data that still exists. What a shorter period deleted doesn't come back.

Each change is recorded in the audit log, with the old and the new period.

## What it covers

Everything of the website is kept for its period, by the day each event belongs to in the website's timezone:

- raw events, sessions and daily totals;
- the events you [imported](../use/import-data.md): an import only accepts days within the period.

Reports, exports and the Stats API only offer date ranges within the period: a range that starts earlier is refused.

The usage counts for invoices are kept regardless; they contain no data about visitors.

## How it works

The reports hide data older than the period as soon as it changes. A daily run then deletes that data from the
databases, and the backups that still hold it expire within 30 days. If a backup is ever restored, the newest
retention periods are set again, so hidden data stays hidden and is deleted again.

[Data guarantees](guarantees.md) states every promise in one place.
