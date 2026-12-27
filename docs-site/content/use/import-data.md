# Import data

Bring your history with you: Open Metrics imports events from **Google Analytics 4** and from **CSV files**. Every
row is checked first, and nothing is added unless the whole file is valid.

## In the app

Open **Settings → Data** and choose the website in the site selector. Under **Imports**, pick the file format, the
environment and the file. The app previews the first rows and shows how each column is imported, so a missing or
misspelt column is caught before the upload. **Upload and import** sends the file and starts the import; the list
below shows its progress, and the rows that cannot be imported if it fails. Owners and admins can import; other
members see the imports.

## With the API

1. **Create** the import: `POST /api/v1/sites/{site_id}/imports` with the source (`ga4` or `csv`), the file's name
   and its exact size in bytes. You get an `upload_url`, valid for one hour.
2. **Upload** the file with one HTTP `PUT` to `upload_url`, for example
   `curl -T events.json "<upload_url>"`.
3. **Start** it: `POST /api/v1/imports/{import_id}/start`. Follow its progress with
   `GET /api/v1/imports/{import_id}`.

Owners and admins can import, signed in: API keys can't import yet. The operations are under the tag *Imports* of
the [OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml).

An import **fails without adding anything** when a row is invalid. It then lists the first 100 bad rows with their
row number, the field and the reason, so you can fix the file and import it again.

## Which days can be imported

Each event's day, in your website's timezone, must be:

- within the website's **retention period** (24 months unless you chose fewer), and not in the future;
- **before the first day the website tracked data** in that environment, so no day is counted twice;
- outside the days an **earlier import** added.

Imported events are marked as imported. Reports, retention and [deletion requests](../privacy.md) treat them like
tracked events. To remove an import, delete its days with a deletion request.

Limits: files of up to 512 MiB and 10 million rows, and one import at a time per organization.

## Google Analytics 4

Open Metrics reads GA4's **BigQuery export**, one event per line. Export a day table as newline-delimited JSON:

```sh
bq extract --destination_format NEWLINE_DELIMITED_JSON \
  'my-project:analytics_123456789.events_20260301' gs://my-bucket/events_20260301.json
```

Several days can go into one file, one after the other.

| GA4 | Open Metrics |
| --- | --- |
| `page_view` | `pageview`; other event names stay as they are |
| `session_start`, `first_visit`, `user_engagement` and other bookkeeping events | Skipped |
| Events without `user_pseudo_id` (sent without consent) | Skipped |
| `page_location`, `page_referrer` | Page and referrer, with UTM parameters from `collected_traffic_source` if the page has none |
| `ecommerce.purchase_revenue` (purchases) or `value`, with `currency` | Revenue |
| Other event parameters | Custom properties, at most 50 per event |
| `geo`, `device` | Country, region, city, browser, operating system, device type |

Visitors are counted per day, as with tracked data.

## CSV files

A CSV file has a header row, uses UTF-8 and commas, and quotes values that contain commas, quotes or line breaks
(RFC 4180). The columns can come in any order; a column the format does not know makes the file fail, so a typo
is never ignored.

| Column | Required | Value |
| --- | --- | --- |
| `timestamp` | Yes | Date and time with an offset: `2026-03-01T12:00:00Z` or `2026-03-01T13:00:00+01:00` |
| `name` | Yes | The event's name, such as `pageview` or `signup` |
| `visitor_id` | Yes | Anything that identifies the visitor in your data, such as your own anonymous ID |
| `url` | For `pageview` | The page's full URL; UTM parameters are read from it |
| `referrer` | | The referrer's full URL |
| `country_code` | | Two-letter code, such as `DE` |
| `region`, `city` | | Names |
| `browser`, `browser_version` | | Such as `Firefox` and `124` |
| `os`, `os_version` | | Such as `macOS` and `14` |
| `device_type` | | `desktop`, `mobile` or `tablet` |
| `revenue_amount`, `revenue_currency` | | Together: an amount such as `19.99` and a currency such as `EUR` |
| `properties` | | Custom properties as a JSON object, such as `{"plan": "pro"}` |

Names, URLs, revenue and properties follow the same rules as [custom events](../track/custom-events.md).

```csv
timestamp,name,visitor_id,url,properties
2026-03-01T09:00:00Z,pageview,v-1,https://example.com/pricing,
2026-03-01T09:05:00Z,signup,v-1,,"{""plan"": ""pro""}"
```
