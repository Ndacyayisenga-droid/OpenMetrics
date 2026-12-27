# Export data

Download a website's raw events or sessions, to keep a copy or to analyse them elsewhere.

## Export once

Open **Settings → Data**, choose the website in the site selector, and fill in **Exports**:

- **Data:** raw events, or sessions.
- **Format:** CSV (with a header row) or Parquet.
- **Environment:** one, or all.
- **From** and **To:** a range of dates in the website's timezone, within the retention period and ending today at the
  latest.

Select **Export**. The export is ready within minutes, and you get an email with its link. The list shows each export
with its state, its rows and size, and a **Download** link. Owners and admins can export; other members see the
exports.

- The **file** is kept for 7 days after it is ready, then deleted.
- A **download link** works for 24 hours; the list hands out a new one while the file exists. Each link handed out is
  recorded in the audit log.
- An export has at most 50 million rows; export fewer days if it is larger. An organization can have two exports in
  progress at a time.

## Export regularly

Under **Scheduled exports**, choose the data, the format, the environment and the frequency:

- **Daily:** the previous day.
- **Weekly:** the previous week, Monday to Sunday.
- **Monthly:** the previous calendar month.

Each period is exported once after it ends, in the website's timezone, and the export appears in the list as above.
A website can have up to 5 schedules.

## What a file contains

**Raw events:** one row per event, in time order: the event's ID, environment, time and day, name, the daily visitor
hash, page (host and path), referrer, channel and campaign (`utm_`) parameters, location, browser, operating system,
device type, the custom properties as JSON text per type, revenue, and whether the event was valid and whether it came
from a bot. Deleted events are never exported.

**Sessions:** one row per visit: environment, day, visitor hash, start and end, number of events and pageviews, entry
and exit pages, referrer, channel, campaign parameters, country, browser, operating system and device type.

There are no IP addresses in either: they are never stored.

## With the API

API keys can't export yet: the app does it through the Management API as the signed-in member
(`/api/v1/sites/{site_id}/exports` and `/api/v1/sites/{site_id}/export-schedules`, tag *Exports* of the
[OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml)).

## After you download

A downloaded file is yours to look after: deleting data in Open Metrics doesn't reach copies already downloaded, and
files exported before a deletion keep what they had. [Data guarantees](guarantees.md) explains what deletion covers.
