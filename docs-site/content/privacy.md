# Privacy

Open Metrics is built to learn as little about your visitors as possible while still counting them.

## In short

- **No cookies.** The script stores nothing on the visitor's device: no cookies, no local storage, no fingerprinting.
  It only reads the opt-out flag described below.
- **No stored IP addresses.** IP address and browser are used in memory only, and never stored or logged.
- **No tracking across days.** A visitor is recognised only within one day.
- **Less detail in addresses.** Query strings are removed from page addresses, except the five `utm_` campaign
  parameters.
- **Location stops at the city.** Never coordinates, postal codes or street addresses. Each website can store less:
  the country and region only, or the country only.
- **Data is deleted after 24 months,** or sooner if you choose a shorter retention period for a website (1, 3, 6
  or 12 months). Older data disappears from reports at once and is deleted within a day.
- **Servers in the European Union.**

## How visitors are counted without cookies

For each event, Open Metrics computes a hash:

```text
visitor = hash(secret of the day, IP address + browser)
```

The secret is different for every website and every day, and is deleted about an hour after the day ends. After
that, nobody, including us, can compute the same hash again. So a visitor's events of one day belong together, which
is what daily visitor counts need, but the same person can't be followed from one day to the next.

## What is stored

| Data | Kept |
| --- | --- |
| Page address and previous website | Domain, path and `utm_` parameters: 24 months |
| Country (and region and city, if available) | 24 months |
| Browser, operating system, device type | 24 months, without the full browser text |
| Daily visitor hash | 24 months |
| Event name, properties, revenue | As you send them: 24 months |
| IP address, full browser text | **Never stored** |

24 months is the default retention period. If a website keeps less, everything in this table is kept for that
shorter period instead.

## What you are responsible for

Properties are stored as you send them, so **don't send personal data** such as email addresses or names.

We don't claim that the data is anonymous, that using Open Metrics alone makes you "GDPR compliant", or that you never
need consent. That depends on the laws that apply to you and how you use the service. The **Privacy and data
processing** page in the app has the full details.

## Your privacy settings

Each website has its own privacy settings in **Settings → Privacy**: how long its data is kept, the pages and networks
it leaves out, your own visits, Do-Not-Track and location precision. Owners and admins of the organization change
them; other members see them. Shortening the retention period deletes older data, so it asks first: data older than
the new period is hidden at once and deleted within a day, and raising the period again does not bring it back.

## Excluding pages and networks

In **Settings → Privacy**, for the website chosen in the site selector, **Exclusions** lists pages and IP addresses whose events you don't want, for example your
admin pages, your office network or a test runner. One entry per line, at most 50 of each:

- **Excluded pages:** paths such as `/admin/**` or `/preview/*`. `*` stands for any characters within one part of the
  path and `**` for any number of parts, so `/admin/**` excludes `/admin` and every page under it. The query string
  doesn't count, and upper and lower case differ.
- **Excluded IP addresses:** an address such as `192.0.2.7`, or a range such as `203.0.113.0/24` or `2001:db8::/32`.
  For events sent from a server, the visitor address in `context.ip` counts.

Events that match are dropped as they arrive: they are never stored, never shown in reports and never billed. The
visitor's IP address is only compared with your ranges, never stored or logged. Changes apply within a minute.

## Your own visits and opting out

To leave out your own visits, open your website in each browser you use, open the browser's developer console and run:

```js
localStorage.setItem("openmetrics_ignore", "1")
```

The script then sends nothing from that browser. Run `localStorage.removeItem("openmetrics_ignore")` to be counted
again; clearing the site's data in the browser does the same. Settings → Privacy shows both lines.

Your visitors can opt out the same way. A button on your privacy page that sets the flag stops tracking in their
browser at once:

```html
<button type="button" onclick="localStorage.setItem('openmetrics_ignore', '1'); this.textContent = 'You are opted out';">
  Opt out of analytics
</button>
```

The script only reads this flag; it is written only when you or your visitor asks.

## Location precision

In Settings → Privacy, **Location precision** says how precisely the location of a visit is stored:

- **City:** country, region and city (the default).
- **Region:** country and region, no city.
- **Country only:** no region or city.

The location is looked up from the visitor's IP address, which is never stored, and only what you choose is kept. A
change applies to new visits within a minute; visits stored before keep what they have. Reports then leave out what the
website no longer collects and say why, and the Stats API marks such a breakdown with `not_collected`. Region and city
also need a city-level GeoIP database on the server.

## Do-Not-Track and Global Privacy Control

Some browsers tell websites that their user doesn't want to be tracked: Do-Not-Track, and its successor Global Privacy
Control, which Firefox, Brave and DuckDuckGo support. Open Metrics counts visits without cookies or personal data;
whether you have to honour these signals depends on the law that applies to you. They are ignored by default. To honour
them, turn on **Do-Not-Track and Global Privacy Control** in Settings → Privacy:

- Events from a browser that sends either signal are dropped as they arrive: never stored, never shown in reports and
  never billed. Changes apply within a minute.
- The tracking snippet gets `data-dnt`, so the script sends nothing at all from such a browser. Copy the snippet again
  after turning the setting on. A snippet without it still works: the browser sends the signal with every request, and
  the events are dropped on arrival.
- A first-party proxy has to forward the `DNT` and `Sec-GPC` headers; the proxy examples do.

Your visitor numbers then drop by the share of visitors with a signal on.

## Deleting data

When you remove a website or delete your account, the data disappears from the app at once, is deleted from the
databases within 7 days, and is gone from backups within 30 days.

You can also delete part of a website's data, for example spoofed traffic on some days, an environment, or events
that carried an email address by mistake: choose an environment, a range of dates, an event name or a property value,
or a combination. Deleting an environment (other than production) removes it, its tracking key and its events
in the same way. The matching events disappear from reports within a few minutes, with the same 7 and 30 days as
above. Only events received before you asked are deleted, and a deletion cannot be undone. Owners and admins can do
this in **Settings → Data**, which shows what will be deleted before asking for confirmation and lists each deletion
with its state and when it was completed, or with the Management API
(`POST /api/v1/sites/{site_id}/deletion-requests`).

**Settings → Data** also exports a website's raw events or sessions as CSV or Parquet, once or every day, week or
month, and [imports](use/import-data.md) data from Google Analytics 4 or CSV files.

## Audit log

Every change to a website's settings, keys and data is recorded: retention and privacy settings, exports and each
download link handed out, imports, and deletions with each step of their processing. A record says who acted (a
member, or Open Metrics itself for background work), on what, when, and what changed. It holds no other personal
data. Records cannot be changed. Owners and admins read them in **Settings → Audit log**, or with the Management API
(`GET /api/v1/organizations/{organization_id}/audit-log`).
