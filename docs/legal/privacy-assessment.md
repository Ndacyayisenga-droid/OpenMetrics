# Legal assessment of the privacy method (Phase 1)

- **Status:** prepared for counsel; **the assessment has not taken place yet**, so no findings are recorded below.
- **Issue:** [#84](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/84). The assessment is a Phase 1 exit criterion and must be done before public availability ([ARCHITECTURE.md](../ARCHITECTURE.md) section 15.4).
- **Scope:** the visitor-identification method, the default settings, the consent position in the target markets, and every statement customers see about privacy ([ARCHITECTURE.md](../ARCHITECTURE.md) section 21.4, questions 15 and 16).

This page is written to be sent to counsel as it is. It describes what the software does today, in the repository's current state. It is not legal advice and makes no claim about the legal status of the data. The product itself does not claim that the data is anonymous, that it is "GDPR compliant", or that consent is never needed.

## 1. What Open Metrics is

A web analytics service. A website owner (our customer) adds a small script to their pages, and the script sends page views and custom events to Open Metrics. The customer sees aggregated reports: visitors, page views, top pages, referrers, countries, browsers, operating systems and devices. The service runs on one server in the EU. Open Metrics is the customer's processor for the visitor data; the customer is the controller and decides whether and how to use it.

## 2. What happens to a visitor's data

1. **The browser loads the script** (`om.<hash>.js`). It comes from our server or, later, from a pull CDN (not chosen yet). The script stores nothing on the device: no cookies, no localStorage, no sessionStorage, no other identifier. It reads one localStorage key, `openmetrics_ignore`: while it holds a value, the script sends nothing. The key is never written by the script; the site owner sets it in their own browser, or the site sets it when a visitor opts out (feature T10). When the site honours Do-Not-Track and Global Privacy Control (site setting, off by default, feature T11), the script also reads `navigator.doNotTrack` and `navigator.globalPrivacyControl` and sends nothing if either is on; ingest then also drops requests with the `DNT: 1` or `Sec-GPC: 1` header. It reads the page URL, the referrer and the event name and properties the site sends.
2. **The browser sends the event** to `/t/v1/events` on our server. The request carries, as every HTTP request does, the visitor's IP address and the browser's `User-Agent`.
3. **The reverse proxy (Caddy)** forwards the request. Its access log keeps method, host, path, status, size and duration. It does not keep the client address or any request header.
4. **The backend**, in memory only:
   - looks up the **country** for the IP address in a local database (DB-IP Country Lite). The software can also store the **region and city** when it is given a city-level database (DB-IP City Lite or similar, Phase 2, issue #94). The deployed image ships the country database, so region and city are not looked up; switching to a city database needs this assessment updated first (section 9).
   - computes the **visitor ID**: `HMAC-SHA256(salt, IP address ‖ User-Agent)`, truncated to 64 bits. The salt is random, one per site per calendar day in the site's timezone. It is kept in PostgreSQL for the current day; the previous day's salt is deleted about 45–60 minutes after midnight. After that, nobody, including us, can recompute a visitor ID from an IP address and user agent.
   - **midnight carry-over** (from Phase 2, [ARCHITECTURE.md](../ARCHITECTURE.md) section 6.3): so that a visit does not split at midnight, during the first 30 minutes of a day the visitor ID is also computed with the previous day's salt; if that ID had an event in the last 30 minutes, the event keeps it, and so does the rest of that visit (until a gap of more than 30 minutes). This links a visitor's events across midnight for one continuing visit. The information needed for it is kept in memory only.
   - parses the **user agent** into browser, browser version, operating system, OS version and device type, and flags known bots.
   - applies **rate limits** per IP address, kept in memory for 10 seconds.
   - **discards** the IP address and the raw user agent. Neither is written to the database, the logs or the error reports. Automated tests check this: tracking requests with known addresses, then a search of every ClickHouse table and query log, a PostgreSQL dump, the database servers' logs and the application logs (`PrivacyIntegrationTests`), and of the error reports (`ErrorTrackingIntegrationTests`).
5. **The event is stored** in ClickHouse (section 3).

## 3. What is stored

**Per event (ClickHouse table `events`):**

| Field | Content |
| --- | --- |
| Site, environment | Which customer site and environment the event belongs to |
| Local date, timestamp, received time | When it happened, to the millisecond |
| Event ID | A random ID the script creates, to remove duplicates |
| Event name | `pageview`, or a name the site chooses (for example `signup`) |
| Visitor ID | The daily hash of section 2. It links the events of one browser on one IP address within one day of the site's timezone |
| Hostname, path | The page, **without the query string and fragment**, except the five UTM parameters (`utm_source`, `utm_medium`, `utm_campaign`, `utm_term`, `utm_content`) |
| Referrer host and path | The previous page, also without its query string |
| Channel | Derived from the referrer and UTM parameters (direct, search, social, …) |
| Country | Two-letter country code |
| Region, city | English names of the region and city. Empty with the deployed country database; stored only after a switch to a city-level database (section 9). Approximate: often the provider's location. A site can store fewer (location precision, feature P8): country and region only, or country only; the finer fields then stay empty |
| Browser, browser version, OS, OS version, device type | Parsed from the user agent |
| Properties, revenue | Whatever the site sends with custom events. The installation guide tells customers not to send personal data (names, email addresses, phone numbers, user IDs); the software cannot enforce this |
| Bot flag | Known bots are stored but left out of every metric and of usage |

Not stored: IP addresses, the raw user agent, cookies, device identifiers, region and city (with the deployed country database), coordinates, postal codes, the full query string, request headers.

**About customers (PostgreSQL):**
- dashboard users: email address, name and language from the identity provider (Zitadel);
- organizations, sites and their hostnames, tracking keys;
- an audit log of changes (who, what, when; no visitor data);
- deletion requests;
- addresses the email provider reported as bouncing or complaining, as a SHA-256 hash with the reason (no address), so no more email goes to them;
- daily usage counts per site, used for billing.

**Elsewhere:**
- Container logs: five files of 10 MB per container, without client addresses.
- Error reports to an error-tracking service (Sentry or GlitchTip, not chosen yet), with email and IP addresses scrubbed and no request headers, users or query strings ([operations.md](../operations.md)).

## 4. Defaults (the same for every site in Phase 1)

| Setting | Value |
| --- | --- |
| Visitor identification | Daily salt, as above. A longer window would link visits over more days; it is only possible after a new legal assessment ([ARCHITECTURE.md](../ARCHITECTURE.md) section 6.2) |
| Storage on the device | None |
| Location | Country only |
| Retention | 24 months, then deleted automatically |
| Deletion on request | A deleted site or account is invisible at once, deleted from the live systems within 7 days, and gone from backups within 30 days |
| Backups | Nightly, encrypted, kept 30 days, in object storage in another location ([backups.md](../backups.md)) |
| Hosting | One server in the EU; providers in section 6 |

## 5. Statements customers see

Counsel is asked to review these texts as they are worded in the product:

| Where | File |
| --- | --- |
| Public privacy page, including the consent paragraph (customers make their own assessment) | `docs-site/content/privacy.md` (https://docs.open-metrics.com/privacy/) |
| Public guarantees page | `docs-site/content/data/guarantees.md` |
| Installation guide (no personal data in event names and properties) | `docs-site/content/integrate/website.md`, `docs-site/content/track/custom-events.md` |
| Metric glossary `/glossary` and `docs-site/content/use/metrics.md` (what "visitors" means and why it cannot be unique over a month) | `apps/web/src/lib/messages.ts`, `glossary.*` keys; [metrics.md](../metrics.md) |
| A site's settings: retention 24 months, country only, IP addresses never stored, no cookies | `apps/web/src/components/websites/settings/PrivacyCard.tsx`, `siteSettings.*` keys |
| README and documentation in the repository | `README.md`, `docs/` |

Changes made while preparing this assessment, because texts contradicted the method:
- The account settings showed sample toggles for "Anonymize IP addresses", "Respect Do Not Track" and "Cookieless tracking", and a retention choice of 14 months. The tracker does not read Do Not Track, and retention is 24 months for every site. The account settings now show the same read-only facts as a site's settings.
- The sample Event Explorer showed an "anonymized" `X-Forwarded-For` and the `User-Agent` for each event. No event keeps either, so the sample no longer shows them.

## 6. Providers (sub-processors)

| Purpose | Provider | Status |
| --- | --- | --- |
| Server | The server that runs Coolify and staging; later its own EU VM, described for Hetzner Cloud in infra/tofu (docs/production-coolify.md, docs/infrastructure.md) | In use for production since 24 December 2026; the hosting provider and its location are to be confirmed by the owner |
| Script delivery (CDN) | A pull CDN with logging off or IP anonymization | Not chosen yet |
| Sign-in for dashboard users | Zitadel, self-hosted on the production server (a managed instance later) | In use |
| Emails to dashboard users (verification codes, password resets) | Brevo (Sendinblue SAS, France): receives the user's email address and the email | In use; opens and clicks are counted without linking them to the address (Brevo has no switch to turn them off for SMTP); data processing agreement to be accepted by the owner |
| Error tracking | Sentry (EU) or self-hosted GlitchTip | Not chosen yet |
| Backups | S3-compatible object storage in another EU location; infra/tofu describes Hetzner Object Storage in another location than the server | Planned with production's own server (docs/infrastructure.md); not applied yet |
| Payments (billing of paid plans) | Stripe: receives billing contacts and payment details of paying organizations, never visitor data | Built (#390); account and data processing agreement to be set up by the owner before paid plans start |

## 7. Questions for counsel

1. Is the stored daily visitor ID personal data (pseudonymous) for us as processor, and for the customer as controller? Does that change once the salt is deleted, about an hour after its day ends? Does the midnight carry-over (section 2, step 4) change the answer?
2. In the main target markets (to be confirmed by the owner when briefing counsel; for example Germany and the rest of the EU), does using Open Metrics as described require the visitor's consent? Consider:
   - Article 5(3) ePrivacy and its national implementations (for example § 25 TDDDG in Germany): no information is stored on or read from the device beyond what every HTTP request sends;
   - the legal basis under the GDPR (legitimate interest of the site owner, Article 6(1)(f)).
3. Are the defaults in section 4 appropriate, in particular 24 months of retention and country-level location?
4. Are the statements in section 5 accurate and free of claims we should not make? What must be added, for example on the controller's responsibilities or the processing roles?
5. The usage counts are kept after a deletion request, as billing records: aggregated, per site and day, without visitor data. Is that compatible with deletion requests, and for how long may or must they be kept (question 16 of section 21.4)?
6. What must the data processing agreement and the list of sub-processors contain before the first customers? Terms, privacy policy and DPA are reviewed in full before the commercial launch (Phase 5); this question is about the early-access phase.
7. Is it acceptable that deleted data stays in encrypted backups for up to 30 days, as stated publicly?

## 8. Findings

To be filled in after the assessment. Each finding names the change it requires and where that change was made.

| # | Finding | Required change | Done in |
| --- | --- | --- | --- |
| — | Assessment not yet held | — | — |

## 9. Conditions

- Any change to visitor identification needs a new assessment, for example a longer salt window, cookies or region and city. So does any new kind of data stored per event ([ARCHITECTURE.md](../ARCHITECTURE.md) section 15.4).
- The assessment records the state of the repository at a commit; note it here when the assessment is held.
