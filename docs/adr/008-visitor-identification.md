# 008. Visitor identification with per-site, per-local-date salts

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.2, 6, 9.3, 15.2 and 15.4; [docs/metrics.md](../metrics.md); decision 1 approved in issue #1; issue #28

## Context

Analytics needs to count visitors without cookies, device storage or stored IP addresses, which are the product's privacy promises (section 15.1). Counting must still be stable within a day, so that "daily unique visitors" means what it says.

Options considered (section 6.2):

1. Daily salt with a server-side hash.
2. A longer salt window (7 or 30 days), giving true multi-day uniques but keeping events linkable for longer.
3. A device identifier in a cookie or `localStorage`, which may require consent in some jurisdictions.
4. Probabilistic estimation of multi-day uniques, approximate and hard to explain.

A daily-rotating hash cannot identify the same person on two days. Earlier drafts still labelled range totals as "unique visitors", which overstated what the numbers mean.

## Decision

- **`visitor_id = HMAC-SHA256(salt[site_id, local_date], ip ‖ user_agent)`**, truncated to 64 bits (`UInt64` in ClickHouse).
- `local_date` is the calendar date in the **site's timezone** when the event is received; it is stored on every event and is also the salt period.
- Each site gets a **new random salt per local date**, stored in PostgreSQL (`daily_salts`) so every instance and restart uses the same value. Salts are kept for the current and previous local date only, then deleted (the previous one for the midnight session bridge in section 6.3, Phase 2).
- The **IP address and user agent are used in memory only**: for GeoIP (country), hashing and rate limiting. They are never stored, never logged, and never sent to error tracking. Server SDKs may pass the end user's IP and user agent in `context`; they are treated the same way.
- The ingest module reads the salt only through the named interface `privacy :: salts` ([ADR 003](003-spring-boot-modular-monolith.md)).
- **Metric labels follow the model** (section 6.4): "Daily unique visitors" per local date; "Visitors" over a range is the **sum of daily unique visitors** ("a person who visits on three days counts three times"); "Average daily visitors". Never "unique people". The glossary in `docs/metrics.md` states the known over- and under-counts.
- A longer identification window is a possible later, opt-in site option **only after a legal assessment**. Device storage and probabilistic multi-day estimation are not planned.

## Consequences

- No cookies, no consent banner for identification on our side, and nobody (including us) can recompute a stored `visitor_id` from an IP and user agent once the salt is deleted (section 9.3).
- Multi-day ranges over-count returning visitors by design; the dashboard labels and glossary say so, and every metric has a golden-dataset test.
- Shared networks under-count, changing IPs and multiple devices over-count; these limitations are documented, not hidden.
- Salt generation, rotation and deletion are scheduled tasks ([ADR 012](012-scheduled-tasks-with-database-lock.md)) and part of the privacy module's tests.
- Open Metrics does not claim the data is anonymous or that the product is "GDPR compliant"; a legal assessment of this method is a Phase 1 exit criterion (section 15.4). Any change to the identification method needs a new assessment and a new ADR.
