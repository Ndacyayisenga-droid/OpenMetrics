# Privacy

Open Metrics is built to learn as little about your visitors as possible while still counting them. This page
describes what the script sends, what Open Metrics does with it, how long it keeps it and why. It describes the
method; it is not legal advice.

## In short

- **No cookies.** The script stores nothing on the visitor's device: no cookies, no local storage, no fingerprinting.
  It only reads the opt-out flag described below.
- **No stored IP addresses.** IP address and browser are used in memory only, and never stored or logged.
- **No tracking across days.** A visitor is recognised only within one day.
- **Less detail in addresses.** Query strings are removed from page addresses, except the five `utm_` campaign
  parameters.
- **Location stops at the city.** Never coordinates, postal codes or street addresses. Each website can store less:
  the country and region only, or the country only.
- **Data is deleted after 24 months,** or sooner if you choose a shorter [retention period](data/retention.md) for a
  website (1, 3, 6 or 12 months). Older data disappears from reports at once and is deleted within a day.
- **Servers in the European Union.**

## What the script sends

For every pageview or custom event, the script sends:

- the address of the page, and the address of the page the visitor came from (the referrer), if the browser gives one;
- the event's name, and for custom events the properties and revenue your website adds;
- a random event ID, so that an event sent twice is counted once.

As with every request on the internet, the visitor's IP address and the browser's user agent reach the server with
it. The script reads nothing else from the browser and sets nothing in it.

## How visitors are counted without cookies

For each event, Open Metrics computes a hash:

```text
visitor = hash(secret of the day, IP address + browser)
```

Precisely: the first 64 bits of `HMAC-SHA256(secret, IP address ‖ user agent)`.

The secret is different for every website and every day in the website's timezone, and is deleted about an hour
after the day ends. After that, nobody, including us, can compute the same hash again. So a visitor's events of one
day belong together, which is what daily visitor counts need, but the same person can't be followed from one day to
the next. So that a visit doesn't split at midnight, a visitor who was active in the last 30 minutes of a day and
comes back within 30 minutes keeps that day's hash until the visit ends. [Metrics explained](use/metrics.md#known-limitations)
says what this means for the numbers.

## What is stored

| Data | Used for | Kept |
| --- | --- | --- |
| Page address | Top pages and campaigns | Domain, path and the five `utm_` parameters (`utm_source`, `utm_medium`, `utm_campaign`, `utm_term`, `utm_content`): 24 months. The rest of the query string and the `#fragment` are removed before storage, because they often contain email addresses, tokens or search terms. |
| Previous website (referrer) | Where visitors come from | Domain and path: 24 months. Query string and fragment are removed. |
| Country (and region and city, if available) | The countries card and **Reports → Locations** | 24 months. Never coordinates, postal codes or street addresses. |
| Browser, operating system, device type | Browsers, systems and devices (desktop, mobile, tablet); recognising bots, whose events are not counted | Browser and operating system with their major version, the device type and the bot mark: 24 months. The full browser text is never stored. |
| Daily visitor hash | Counting visitors per day | 24 months, with each event |
| Event name, properties, revenue | Custom events and revenue reports | As you send them: 24 months |
| IP address | Looking up the location (with a database on the server; the address is not sent anywhere), the visitor hash, and rate limits against abuse | **Never stored or logged**, only in memory while the request is handled |

24 months is the default retention period. If a website keeps less, everything in this table is kept for that
shorter period instead. Daily totals built from the events are kept as long as the events. The usage counts for
invoices (events per day and website) contain no data about visitors.

## Where an IP address appears

The reverse proxy in front of the service sees visitors' IP addresses as part of the network connection. Its logs
record the method, address, status and duration of requests, without the client's IP address, port or headers. The
service doesn't log requests to the tracking endpoint, and its application logs contain no client addresses.
Automated tests send events with known addresses and check that none of them ends up in the databases or in any log.

## What you are responsible for

Properties, page paths and UTM values are stored as you send them, so **don't send personal data** such as email
addresses or names, in properties or in URLs (for example `/reset/ada@example.com` or `utm_term=ada@example.com`). The
personal-data guard warns about values that look like an email address, a phone number, a payment card number, an IBAN
or an IP address, or rejects such events if you set it to block.

We don't claim that the data is anonymous, that using Open Metrics alone makes you "GDPR compliant", or that you never
need consent. Whether the visitor hash counts as personal data, and whether you need consent or must mention Open
Metrics in your privacy policy, depends on the laws that apply to you and how you use the service, for example on
the properties you send. Make your own assessment, with legal advice where you need it.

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
website no longer collects and say why, and the Stats API marks such a breakdown with `not_collected`.

### How precise the location is

The location comes from looking up the IP address in a GeoIP database (DB-IP) on the server, when the event arrives.
Only the result is kept: the two-letter country code and, with a city-level database, the English names of the region
(state or province) and the city. The country is usually right. The region and city are often where the visitor's
internet provider routes its traffic, which can be tens or hundreds of kilometres away; visitors on mobile networks,
VPNs or company networks can appear in another region or country altogether. A location is never more precise than a
city, and is not suited to locating a person.

Region and city need a city-level database. The standard installation has a country-level one, so region and city
stay empty there, whatever the setting says. Without a country, region and city stay empty too.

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
databases within 7 days, and is gone from backups within 30 days. You can also
[delete part of a website's data](data/delete-data.md), such as events that carried an email address by mistake, and
[export](data/export-data.md) or [import](use/import-data.md) data in **Settings → Data**.
[Data guarantees](data/guarantees.md) states every promise, and what deletion doesn't cover: backups until they expire,
downloaded exports, and the usage counts for invoices.

## Audit log

Every change to a website's settings, keys and data is recorded: retention and privacy settings, exports and each
download link handed out, imports, and deletions with each step of their processing. A record says who acted (a
member, or Open Metrics itself for background work), on what, when, and what changed. It holds no other personal
data. Records cannot be changed. Owners and admins read them in **Settings → Audit log**, or with the Management API
(`GET /api/v1/organizations/{organization_id}/audit-log`).

## Your account

For your own account, Open Metrics keeps your name and email address, which come from the sign-in provider, and your
organization's websites and settings. [Deleting your account](data/guarantees.md#deleting-your-account) blocks it at
once, then deletes it with the organizations you are the only member of and their websites' data.

The emails of the sign-in provider, such as verification codes and password resets, are sent through Brevo
(Sendinblue SAS, France), which receives your email address for that purpose. Brevo counts opens and clicks of these
emails without linking them to your address.
