# backend

The OpenMetrics backend: one Spring Boot application (Java 25, Spring Boot 4) organized as a modular monolith. See [docs/ARCHITECTURE.md](../../docs/ARCHITECTURE.md), section 5.3.

It is a self-contained Maven project with its own wrapper (`mvnw`, Maven 3.10). The Spring Boot parent manages dependency and plugin versions; the build also writes a CycloneDX SBOM into the jar (`META-INF/sbom/application.cdx.json`).

## Build and run

Requires JDK 25 (see `.sdkmanrc` at the repository root) and Docker: the integration tests start PostgreSQL and ClickHouse in Testcontainers, and the backend needs both databases to start. Run from `services/backend`:

```bash
./mvnw verify                                                   # compile, test (Docker), build target/backend.jar
docker compose -f ../../deploy/docker-compose.yml up -d --wait  # local PostgreSQL, ClickHouse, Zitadel, Mailpit
./mvnw spring-boot:run                                          # start on http://localhost:8080; applies the migrations
curl http://localhost:8080/actuator/health
```

## Databases and migrations

| Database | Configuration | Default (local stack) | Migrations |
| --- | --- | --- | --- |
| PostgreSQL (primary `DataSource`) | `spring.datasource.url`, `.username`, `.password` (`SPRING_DATASOURCE_URL`, ...) | `jdbc:postgresql://localhost:5432/openmetrics`, `openmetrics` / `openmetrics` | `db/postgres`, by Spring Boot's Flyway support (`spring.flyway.*`) |
| ClickHouse (`@ClickHouse DataSource`) | `openmetrics.clickhouse.url`, `.username`, `.password`, `.timeout` (`OPENMETRICS_CLICKHOUSE_URL`, ...) | `jdbc:clickhouse://localhost:8123/openmetrics`, `openmetrics` / `openmetrics`, `10s` (longest wait for a connection or an answer, so a stalled ClickHouse fails requests instead of holding them) | `db/clickhouse`, by a second Flyway instance (`ClickHouseConfiguration`); `openmetrics.clickhouse.migrations.enabled=false` turns it off |

The migrations run on startup, ClickHouse first; a failing migration stops the application. The defaults are the local stack's development credentials; deployments set the environment variables. Writing migrations and the expand → migrate → contract rule: [db/README.md](../../db/README.md).

Inject the ClickHouse beans with the `@ClickHouse` qualifier; unqualified `DataSource`, `JdbcTemplate` and `Flyway` beans are PostgreSQL's.

## Tests

| Command | Runs | Needs Docker |
| --- | --- | --- |
| `./mvnw test` | Unit and module boundary tests (Surefire) | No |
| `./mvnw verify -DskipITs` | The same, plus packaging | No |
| `./mvnw verify` | Unit, boundary and integration tests (Failsafe) | Yes |
| `./mvnw verify -DskipUnitTests` | Integration tests only | Yes |

- Tests that start the application extend `AbstractIntegrationTest`: it starts PostgreSQL and ClickHouse once per test run in Testcontainers (the images of the local stack) and points the application at them, so every such test runs the migrations. Its inherited `integration` tag sends them to Failsafe. `MigrationsIntegrationTests` checks both schema histories.
- **Tenant isolation:** `TenantIsolationIntegrationTests` (docs/ARCHITECTURE.md sections 10.2, 15.1 and 16) calls every operation of `contracts/openapi.yaml` with fresh data: organization A (its owner and a site) and an unrelated user B. For each operation:
  - B is refused with `403 forbidden` or `404 not_found`, with the request's `request_id`. For operations on the caller's own account (`/me`, the organization list), B gets their own data and nothing of A's.
  - A tracking key gets `401 unauthenticated`.
  - Neither changes A's data.
  - A's owner then gets the contract's success status with the same request, so the refusals come from authorization, not from an invalid request.
  - Every operation needs an entry in the test's `CASES`, so the build fails until a new operation is covered. An operation the backend does not serve yet is listed as pending with its issue; once it is served, the test fails until its entry gives a valid request.
- **Golden dataset:** `stats/GoldenDatasetIntegrationTests` checks every Phase 1 metric against the hand-checked dataset in [tools/golden](../../tools/golden/README.md):
  - It sends the dataset through `POST /t/v1/events` to two sites in different timezones, and sets the application's `Clock` bean (`ClockConfiguration`) to each request's time, so the events land on several days.
  - Every metric must equal the dataset's expected value. It is read twice: from the raw events, and from the daily rollup for the built days.
- All other tests are unit tests and must not need Docker.

CI runs three backend jobs in parallel when `services/`, `db/` or `contracts/` change: **build, unit and boundary tests** (`verify -DskipITs`), **integration tests** (`verify -DskipUnitTests`) and **image, smoke test** (the image against the local stack). The CodeQL workflow (`.github/workflows/codeql.yml`) analyses the backend on every pull request and fails on findings.

## API interfaces from the contract

The Management and Stats API is implemented against interfaces generated from [`contracts/openapi.yaml`](../../contracts/openapi.yaml) (docs/ARCHITECTURE.md, sections 1.1 and 10.3), so the backend cannot drift from the contract.

- The [OpenAPI Generator](https://openapi-generator.tech) Maven plugin (`spring`, interface only, Spring Boot 4, Jackson 3, Jakarta) writes them to `target/generated-sources/openapi` on every build; they are not committed. Change the contract and the next build changes the interfaces.
- One interface per contract tag in `com.openmetrics.api` (for example `MeApi`, `SitesApi`), DTOs as records in `com.openmetrics.api.model`. Error responses use Spring's `ProblemDetail`.
- The interfaces have no default methods. A controller implements the whole interface of its tag, so a contract change that it does not follow (a renamed operation, a changed parameter or response type) fails the build.
- The interfaces carry the contract's Bean Validation constraints. `ApiExceptionHandler` answers violations with `422 validation_failed` and unreadable bodies with `400 bad_request`, as `application/problem+json` with a reason code from `contracts/reason-codes.yaml`. The per-field `errors` array is not filled yet.
- `api` is an open Spring Modulith module: every module may use its types.

**Request ids:** `RequestIdFilter` runs before every other filter and gives each request an id. Every response carries it in `X-Request-Id`, problem details repeat it as `request_id` (`Problems.of`), audit records store it, and each log line of the request prints it after the level (`logging.pattern.level`), so an id quoted in a support request finds the request's log lines. An `X-Request-Id` sent by the client is ignored. A response replayed for an `Idempotency-Key` keeps the body of the request that ran, including its `request_id`, and has the replay's own id in the header.

A controller lives in the module that owns the operations and is package-private, for example `identity/MeController implements MeApi`. `GET /api/v1/me` returns the signed-in user's profile; `DELETE /api/v1/me` is still a stub that returns `501 Not Implemented`.

## Authentication

`/api/**` needs an access token from the identity provider (OIDC resource server, `identity/IdentitySecurityConfiguration`); requests without a valid token get `401 unauthenticated` as problem details. Everything else (health, the tracking endpoint) stays open, and in the `ingest` and `worker` roles `/api/**` does not exist (`404`). Set `OPENMETRICS_IDENTITY_AUDIENCE` to the Zitadel project ID, or every token is refused; `pnpm dev:all` does this from `apps/web/.env.local`. Configuration, profile mapping and email verification: [docs/identity.md](../../docs/identity.md#backend).

The integration tests sign their own tokens with a fake identity provider (`TestIdentityProvider`: JWKS and userinfo on a local port), so they need no Zitadel.

## Tracking endpoint

`POST /t/v1/events` (`ingest/TrackingController`, roles `all` and `ingest`) receives events from the browser tracker (`packages/tracker`) in the format of [`contracts/tracking-protocol.schema.json`](../../contracts/tracking-protocol.schema.json). It checks the request as a whole, cheapest first, and refuses it with problem details and a request code from [`contracts/reason-codes.yaml`](../../contracts/reason-codes.yaml):

| Check | Answer |
| --- | --- |
| More requests from the client than `rate-limit-per-client` in the window | `429 rate_limited` with `Retry-After` and `RateLimit-*` |
| More requests in flight than `max-concurrent-requests` (the bulkhead) | `503 service_unavailable` with `Retry-After` |
| No key in the `key` query parameter or the `X-OM-Key` header | `401 missing_key` |
| `Content-Type` other than `application/json` or `text/plain` (sent by `sendBeacon` and the tracker, to avoid a CORS preflight) | `415 unsupported_media_type` |
| The key is unknown, rotated out, expired or belongs to a site being deleted | `401 invalid_key` (`503 service_unavailable` with `Retry-After` if the key cannot be looked up) |
| More requests with the key than `rate-limit-per-key` in the window, from all clients together | `429 rate_limited` with `Retry-After` and `RateLimit-*` |
| The `Origin` header, or the `Referer` if there is no `Origin` or it is `null`, is not an allowed hostname of the key's site | `403 origin_not_allowed` |
| Body over `browser-body-max-size`, by `Content-Length` or while reading (never more than one byte over the limit is read) | `413 payload_too_large` |
| Not JSON | `400 invalid_json` |
| Not `{"events": [...]}` with 1 to 100 events and no other member | `400 invalid_request`, or `413 batch_too_large` over 100 events |

Then each event is checked on its own against the protocol (`ingest/EventValidator`, ARCHITECTURE sections 7.1 and 7.2), and a batch can be partly accepted:

- An event whose `url` is not on an allowed hostname of the site is rejected with `hostname_not_allowed`, after the protocol checks.
- An event that breaks a rule is rejected with the first rule it breaks, by event-level reason code: `invalid_event` (shape, unknown members, `url`, `referrer`, `timestamp`, `schema_version`, `context`), `invalid_event_id` (not a UUIDv7), `invalid_event_name` (also a `pageview` without `url`), `invalid_revenue`, `invalid_property_name`, `nesting_too_deep`, `invalid_array`, `number_out_of_range`, `property_limit_exceeded`.
- Properties are flattened to dotted paths (`cart.coupon`) and split into typed maps (strings, numbers, booleans, arrays, nulls), as the `props_*` columns of the events table store them. Strings longer than 1,024 characters are truncated and reported as the warning `value_truncated`.
- Numbers are read as exact decimals, so integer ranges and the 4 decimal places of revenue are checked on the JSON text.
- Browser timestamps are checked but ignored: the receive time is used. `context` is checked but ignored (it is for server SDKs, Phase 3).

The answer is `202` with `{ "accepted": n, "rejected": [...], "warnings": [...] }`, each issue with the event's `index`, its `event_id` if it is a UUID, the `code` and a `pointer` to the offending member. If no event is valid, nothing is written and the answer is `422 events_rejected` with the same list. The invalid examples in `contracts/examples/tracking/invalid` are part of the tests: each must be answered with the code its file name starts with.

**Tracking keys and hostnames** (ARCHITECTURE sections 5.3 and 7.7): `ingest/TrackingKeyCache` resolves the key through the `sites :: tracking-keys` interface (`TrackingKeyLookup`) and keeps the answer in memory for `key-cache-ttl`, a working key as well as a key that does not work. A rotated, expired or deleted key therefore stops working at most `key-cache-ttl` after the change; a new key works at once. Strings that cannot be a key (`om_pk_` and 16 to 64 letters or digits) are refused without a lookup. The site, environment and timezone of the events come from the key, never from the client, and are passed to the `EventWriter` with them.

Hostnames match exactly, ignoring case, port and a trailing dot (`example.com` does not allow `www.example.com`). A request without `Origin` and `Referer` (a server, or a beacon from a page with `Referrer-Policy: no-referrer`, which sends `Origin: null`) has no header to compare; its events' URLs are still checked. These headers stop casual misuse from other websites; scripts can forge them.

**Client address and rate limits** (ARCHITECTURE sections 7.7 and 15.2): `ingest/ClientAddresses` takes the client address from `X-Forwarded-For` only when the connection comes from a range in `trusted-proxies`, reading from the right and skipping trusted proxies, so a client cannot choose its address; otherwise the connection address is the client. **Behind a reverse proxy, set `trusted-proxies`**, or every visitor counts as the proxy. `ingest/RateLimiter` counts requests per client and per key in fixed windows that start with the first request; an IPv6 address counts by its /64 network. Client addresses are held only as an HMAC-SHA-256 with a secret created at startup, never logged or stored. The counts are per process. A `429` carries `Retry-After` and `RateLimit-Limit`, `RateLimit-Remaining` and `RateLimit-Reset` (seconds until the window ends); the tracker retries it with backoff.

**Enrichment** (ARCHITECTURE sections 7.3 and 8.2): `ingest/EventEnricher` turns each accepted event into what the events table stores, before it reaches the `EventWriter`. Each step is a small class with its own tests:

- **Page** (`PageUrls`): the hostname, and the path without query string and fragment (kept as sent, at most 1,024 characters). Of the query string only `utm_source`, `utm_medium`, `utm_campaign`, `utm_term` and `utm_content` are kept (decoded, trimmed, at most 256 characters; the first of a repeated parameter counts). Everything else in it, such as email addresses, tokens or search terms, is dropped.
- **Referrer** (`PageUrls`): host and path, the same way; for `android-app://` referrers the app's package name. Other schemes are dropped.
- **Channel** (`Channels`), from the UTM parameters and the referrer, first match wins: `paid` (`utm_medium` such as `cpc`, `ppc`, `display`, `paid…`), `email`, `social`, `organic_search`, `referral` (any other referrer or `utm_source`), else `direct`. A referrer on one of the site's own hostnames counts as no referrer.
- **User agent** (`UserAgents`, [Yauaa](https://yauaa.basjes.nl), Apache-2.0): browser and OS with their major versions, and the device type `desktop`, `mobile` or `tablet` (empty if unknown). Yauaa is loaded once at startup (about 1 second and 120 MB of heap) and caches 10,000 user agents.
- **Bots** (`UserAgents`): `is_bot` is set for crawlers, monitoring and HTTP libraries as Yauaa classifies them, headless and automated browsers (`HeadlessChrome`, PhantomJS, Puppeteer, Playwright, Selenium, Lighthouse) and requests without a `User-Agent`. Bot events are accepted and stored with `is_bot` (and only the agent's name), so the dashboard can leave them out and still count them.
- **Location** (`Locations`): the ISO 3166-1 alpha-2 code of the client address in the MMDB database at `geoip-database`, and with a city-level database (DB-IP City Lite, GeoLite2 City) the English names of its region (the first subdivision) and city, cut to 100 characters. Everything is empty if the address is private, not found, or no database is configured (a warning is logged at startup); region and city are empty without a country. The address itself is not stored. The image ships DB-IP Country Lite (see "Container image"), so region and city stay empty there. Tests use `src/test/resources/geoip/OpenMetrics-City-Test.mmdb`, written by `TestCityDatabase`.
- **Local date**: the receive time as a date in the site's timezone (UTC if the timezone is not valid), so daily numbers follow the site's day.
- **Visitor** (`VisitorIds`, ARCHITECTURE section 6.1): `visitor_id` is the first 64 bits of `HMAC-SHA256(salt[site, local_date], ip ‖ user_agent)`, with the address as 16 bytes (IPv4 mapped to IPv6). The same client gets the same id on one local date of one site, and a different one on the next date or another site. The salt comes from the privacy module (`privacy :: salts`, below). Ingest keeps a salt in memory until it has not been used for an hour. If the salt cannot be read or created, the request is answered `503 service_unavailable` with `Retry-After` and nothing is written. The address and the user agent go no further than this step: `EnrichedEvent` has no field that could hold them.

**Storage** (ARCHITECTURE sections 7.3 and 7.4): `ingest/ClickHouseEventWriter` inserts the accepted events of a request as one batch with `async_insert = 1` and `wait_for_async_insert = 1`, so ClickHouse answers only once the rows are written. `202` is sent only after that answer. If ClickHouse fails or does not answer within `openmetrics.clickhouse.timeout`, the answer is `503 service_unavailable` with `Retry-After`; nothing is buffered, the tracker retries.

**Duplicates** (`RecentEvents`): the `event_id`s stored per environment in the last 15 minutes are kept in memory (250,000 at most). A retried event within that time, or an id repeated in one request, is acknowledged and not stored again. Later or across instances a duplicate can still be stored; the stats count `uniqExact(event_id)`. The counter `openmetrics.ingest.events.accepted` (tag `site`) counts stored events.

**Ingest counts** (`IngestCounts`): per UTC day of receipt, site and environment, the events stored (bots left out), stored as bots, acknowledged as retries without storing, and rejected with a reason code in requests with a valid key. They are kept in memory and added to the PostgreSQL table `ingest_daily_counts` (V15) every 10 seconds and on shutdown; a failed write is retried at the next flush. The usage ledger takes its rejected events from them and reconciles its days with them (Usage metering).

**Observed-properties catalogue** (`ObservedProperties`, ARCHITECTURE section 7.2): stored events are collected in memory and written every 10 seconds (and on shutdown) to `observed_event_names` (V12) and `observed_properties` (V8), per environment, with the type of each path (`string`, `integer`, `decimal`, `boolean`, `null`, or an array of one of the first four). The first seen time stays, the last seen time moves. A site has at most 500 distinct event names and 2,000 distinct property paths: an event that would add more is rejected with `event_name_limit` or `property_limit_site` (pointing at `/events/i/name` or `/events/i/properties`); events with known names and paths still pass. Each instance knows a site's names and paths from PostgreSQL for a minute plus those it admitted since, so several instances can go slightly over a limit.

**IP-free logs** (ARCHITECTURE section 15.2): the backend access log is off by default (`server.tomcat.accesslog.enabled`); its pattern has no remote address, and requests to `/t/` are never in it (`IngestConfiguration` marks them for `condition-unless`). The application log pattern has no remote address either. `PrivacyIntegrationTests` sends known addresses through a trusted proxy and fails if one appears in any ClickHouse table or the query log, a PostgreSQL dump, either database's log, the application log at DEBUG or the access log.

`/t/v1/**` has its own security chain (`ingest/IngestSecurityConfiguration`): CSRF checks exempt its path (no session or cookie to protect; the key authorizes), and CORS for every origin without credentials, exposing `X-Request-Id`, `Retry-After` and the `RateLimit-*` headers. Preflights (for `application/json` or `X-OM-Key`) are cached for `cors-max-age`.

Settings, in their own namespace so ingest can run on its own instances (`IngestProperties`):

| Setting (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.ingest.browser-body-max-size` (`OPENMETRICS_INGEST_BROWSER_BODY_MAX_SIZE`) | `32KB` | Largest body with a public tracking key |
| `openmetrics.ingest.max-concurrent-requests` (`OPENMETRICS_INGEST_MAX_CONCURRENT_REQUESTS`) | `64` | Tracking requests handled at once; more are refused at once, not queued, so ingestion cannot take every server thread from the dashboard |
| `openmetrics.ingest.retry-after` (`OPENMETRICS_INGEST_RETRY_AFTER`) | `1s` | `Retry-After` of the `503` |
| `openmetrics.ingest.cors-max-age` (`OPENMETRICS_INGEST_CORS_MAX_AGE`) | `1d` | How long browsers cache a preflight answer |
| `openmetrics.ingest.key-cache-ttl` (`OPENMETRICS_INGEST_KEY_CACHE_TTL`) | `1m` | How long a key lookup is cached (1 second to 1 hour); a rotated or deleted key stops working within this time |
| `openmetrics.ingest.key-cache-max-size` (`OPENMETRICS_INGEST_KEY_CACHE_MAX_SIZE`) | `10000` | Keys cached at most; the least used are dropped first |
| `openmetrics.ingest.trusted-proxies` (`OPENMETRICS_INGEST_TRUSTED_PROXIES`) | empty | Comma-separated address ranges (CIDR) of the reverse proxies whose `X-Forwarded-For` is trusted |
| `openmetrics.ingest.rate-limit-window` (`OPENMETRICS_INGEST_RATE_LIMIT_WINDOW`) | `10s` | Length of a rate-limit window (1 second to 1 hour) |
| `openmetrics.ingest.rate-limit-per-client` (`OPENMETRICS_INGEST_RATE_LIMIT_PER_CLIENT`) | `50` | Tracking requests per client address (IPv6: /64) and window |
| `openmetrics.ingest.rate-limit-per-key` (`OPENMETRICS_INGEST_RATE_LIMIT_PER_KEY`) | `1000` | Tracking requests per key and window, from all clients |
| `openmetrics.ingest.rate-limit-max-entries` (`OPENMETRICS_INGEST_RATE_LIMIT_MAX_ENTRIES`) | `100000` | Clients and keys counted at most; the least used are dropped first |
| `openmetrics.ingest.geoip-database` (`OPENMETRICS_INGEST_GEOIP_DATABASE`) | empty (image: `/app/geoip/dbip-country-lite.mmdb`) | Path of the MMDB GeoIP database, country or city level; empty: events get no location. A file that cannot be read stops the application at startup |

The module's own tests are in `src/test/java/.../ingest`: `TrackingEndpointIntegrationTests` (over HTTP, with a real site and key), `TrackingControllerTests` (the bulkhead, the writer, duplicates, the site limits, a failed key lookup), `DeliveryGuaranteeIntegrationTests` (stored before `202`, a retry stored once, a partly valid batch, `503` with `Retry-After` while ClickHouse is paused), `ClickHouseEventWriterIntegrationTests` and `ClickHouseEventWriterTests`, `CatalogueIntegrationTests` and `ObservedPropertiesTests`, `RecentEventsTests`, `PrivacyIntegrationTests`, `RateLimitIntegrationTests` (429 and its headers over HTTP), `TrackingKeyCacheTests`, `HostnamesTests`, `RateLimiterTests`, `ClientAddressesTests`, `AddressRangeTests`, `EventValidatorTests`, `IngestPropertiesTests`, and for enrichment `EnrichmentIntegrationTests` (what reaches the `EventWriter` over HTTP), `EventEnricherTests`, `PageUrlsTests`, `ChannelsTests`, `UserAgentsTests` and `CountriesTests` (against MaxMind's test database in `src/test/resources/geoip`), and for the visitor hash `VisitorIdsTests`.

## Visitor salts

The privacy module owns the salts of the visitor hash (ARCHITECTURE sections 6.1 and 9.3, ADR 008), in the PostgreSQL table `daily_salts`:

- **`privacy :: salts`** (`DailySalts`): the salt of a site for a local date, 32 random bytes from `SecureRandom`, created on first use. Instances that create it at the same time all get the one stored first (`INSERT ... ON CONFLICT DO NOTHING`, then read). Dates more than two days before or one day after today in UTC are refused, so a deleted salt is never created again.
- **Cleanup** (`SaltCleanup`, worker role): deletes every salt older than the previous local date of its site, computed per timezone like ingest computes `local_date`. Each site therefore keeps two salts at most, and after two days nobody can recompute a stored `visitor_id` from an IP address and user agent. It runs every `salt-cleanup-interval`, first that long after startup, as the job `salt-cleanup` (one instance at a time, see "Roles").

| Setting (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.privacy.salt-cleanup-interval` (`OPENMETRICS_PRIVACY_SALT_CLEANUP_INTERVAL`) | `15m` | Time between two cleanups; an expired salt is deleted at most this long after it expires |

Tests: `SaltsIntegrationTests` (creation, the race between instances, the cleanup across timezones), `VisitorIdsTests` and `EventEnricherTests` (same day, next day, midnight in the site's timezone), and `RoleWiringTests` (the cleanup runs only in `worker` and `all`).

## Deletion lifecycle

A deletion request (ARCHITECTURE section 9.2, ADR 015) is stored in `deletion_requests`, with one row per store in `deletion_tasks`:

- **States** (`DeletionStatus`): `requested → scheduled → running → verifying → completed`. `running` and `verifying` can end as `failed`, and a failed request runs again. A request can be cancelled only before it runs (`requested` or `scheduled`). `completed` and `cancelled` are final.
- **Site deletion** (`DELETE /api/v1/sites/{id}`, owner only): in one transaction, the site is marked deleted, its tracking keys stop working, and the request is created with one `pending` task each for `postgresql`, `clickhouse` and `query_cache`. The answer is `202` with the request and a `Location` to read it. From then on, the site is not served anywhere: the management API, the Stats API and installation answer `404`. Ingest accepts no event for it after its key cache expires (one minute at most).
- **Account deletion** (`DELETE /api/v1/me`, `AccountDeletions`): refused with `409 conflict` while the user is the only owner of an organization with other members. Otherwise, in one transaction, the account is blocked (`users.disabled_at`) and the request is created with one `pending` task for `postgresql`. The answer is `202` with the request. From then on, every request of the user gets `403 account_disabled`, so the account's data is invisible, and the dashboard signs the user out. The sign-in at the identity provider is not deleted (`issues.md` entry 24).
- **Moves** (`DeletionRequests.move(id, from, to, actor)`): only allowed moves, only from the state the request is in (a second caller moving the same request gets `false`), and only inside the caller's transaction. Each move writes `deletion_request.status_changed`. `completed_at` and `cancelled_at` are set by the move that ends the request.
- **Scheduling** (`DeletionScheduling`, worker role, the job `deletion-scheduling`): moves `requested` requests to `scheduled`, the oldest 100 per run. A site deletion first closes the site's open usage days (`UsageMetering.closeOpenDays`), so its events are in the usage ledger before they are deleted (ADR 016); a request whose days cannot be closed stays `requested` and is tried again at the next run. An account deletion waits for its grace period (24 hours), then, in one transaction, requests the deletion of every active site of the organizations the user is the only member of (each its own site deletion, which hides the site) and is scheduled.
- **Cancelling an account deletion:** during the grace period support cancels it in the admin console, on the member of the organization (`POST /internal/admin/v1/account-deletions/{request_id}/cancel`, `AccountDeletionCancellations`), which cancels the request, unblocks the account and writes the audit record with the staff member as actor, in one transaction; afterwards it answers `409 conflict`. Until the console is deployed, `db/runbooks/cancel-account-deletion.sql` (`psql`) does the same in one statement.
- **Execution** (`DeletionExecution`, worker role, the job `deletion-execution`, once a day at 03:00 UTC): starts the `scheduled` requests (`running`), an account deletion only once every site deletion of its user is completed, and deletes their data in each store (`SiteDataStore`) in one batch per store, then moves them to `verifying`:
  - `postgresql` (`PostgresSiteData`): deletes the site, which takes its environments, tracking keys, hostnames, salts and observed event names and properties with it (`ON DELETE CASCADE`), and its ingest counters. Only a site marked `deleting` is deleted. For an account deletion, it deletes the organizations the user is the only member of (refused while one still has a site), then the user with their memberships and idempotency keys; only a blocked user is deleted. The usage ledger is kept (ADR 016), and so are the requests and their audit records.
  - `clickhouse` (`ClickHouseSiteData`): one `ALTER TABLE … DELETE` mutation each for `events`, `events_daily` and `events_daily_staging`, for all sites of the run. Batching once a day keeps the cost of mutations down (section 9.2).
  - `query_cache` (`QueryCacheSiteData`): nothing to delete. The in-process caches (stats results 10 seconds, tracking keys 1 minute) never serve a deleted site and expire on their own; the task is verified once the longest lifetime has passed since the request.
- **Verification** (the job `deletion-verification`, every 15 minutes): waits until ClickHouse has finished the mutations (`system.mutations`), then checks each store for anything left of the site. A request with nothing left is `completed`; one with data left is `failed`.
- **Retries:** a failed request runs again at the next daily run, for its unfinished tasks only. Each task keeps its attempts and last error. After 3 attempts (3 days, within the 7-day promise) the request stays `failed`, is logged as an error and counted in `openmetrics.deletion.escalated` for the operator; alerting on it comes with monitoring (#78).
- **Not yet:** the deletion journal in object storage (`issues.md` entry 23).
- **Reading** (`GET /api/v1/deletion-requests/{id}`): site requests are readable by every member of the organization (viewer and above) until 90 days after they ended. Account requests, and requests of other organizations, answer `404`.

| Setting (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.privacy.deletion-scheduling-interval` (`OPENMETRICS_PRIVACY_DELETION_SCHEDULING_INTERVAL`) | `5m` | Time between two runs of the scheduling job |
| `openmetrics.privacy.account-deletion-grace-period` (`OPENMETRICS_PRIVACY_ACCOUNT_DELETION_GRACE_PERIOD`) | `24h` | How long an account deletion waits before its sites are deleted; support can cancel it until then |
| `openmetrics.privacy.deletion-execution-cron` (`OPENMETRICS_PRIVACY_DELETION_EXECUTION_CRON`) | `0 0 3 * * *` | When the daily deletion runs (Spring cron, UTC) |
| `openmetrics.privacy.deletion-verification-interval` (`OPENMETRICS_PRIVACY_DELETION_VERIFICATION_INTERVAL`) | `15m` | Time between two verification runs |

Tests: `DeletionStatusTests` (every pair of states), `DeletionLifecycleIntegrationTests` (tasks, every move with its audit record, concurrent and refused moves, scheduling with the usage ledger and a failing site), `DeletionRequestsControllerTests` and `SitesIntegrationTests` (reading the request, the 90 days, account requests), `DeletionExecutionIntegrationTests` (a site with data in every table deleted while another site's data stays, retries and escalation, data left after deletion, waiting for mutations and caches, an active site never deleted, a store without deletion), `AccountDeletionIntegrationTests` (an account blocked at once and deleted after its grace period with its site and organization, cancellation with the runbook before and after the grace period, a second deletion, the only owner of a shared organization, an active account or an organization with sites never deleted), and `RoleWiringTests` (the jobs and stores only in `worker`, the endpoints only in `app`).

## Stats queries

The stats module turns metrics, dimensions and a range into ClickHouse SQL (ARCHITECTURE sections 5.5, 6.4, 8.4 and 9.1). The Stats API below uses it.

- **Allow-listed names only** (`Metric`, `Dimension`, `Interval`, `StatsRange.Preset`): the query parameters `metrics`, `dimension`, `interval` and `range` are matched exactly against their API names. Anything else is `422 validation_failed` with a field error. The SQL text is built only from these constants; every value (site, environment, dates, timezone, limit, offset) is a bound parameter.
- **The site comes from authorization:** `StatsQueries` and `StatsRepository` take a `SiteAccess.ReadableSite`, the result of `SiteAccess.readable(user, site)`, never a site id from the request.
- **Metrics:** one expression per metric, the same for a range, a day, an hour or a dimension value. Pageviews and custom events are distinct `event_id`s, so duplicates count once. Visitors is `uniqExact(local_date, visitor_id)`, the distinct (local date, visitor) pairs, which is the sum of daily unique visitors. Average daily visitors is visitors ÷ days, rounded to one decimal. Bots and other environments are always left out; breakdowns count pageviews only, and the pageview's own host is no referrer or source. Custom events by name count every name but `pageview`, with Visitors summed over days per name. Visitors now is the distinct visitors with an event in the last 5 minutes, by event time (the receive time for browsers).
- **Ranges** (`StatsRange`): `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month` and `custom` (`from` and `to`, both included), as local dates in the site's timezone. A range never ends after today and never starts more than 24 months back, so data past the retention period is hidden even before ClickHouse drops its partition. `interval=hour` is allowed for at most 7 days; hours are the site's local hours.
- **Daily rollup** (`DailyRollup`, worker role, the job `events-daily-rollup`): `events_daily` holds per local date, site, environment and event name the distinct events and the `uniqExact` state of the distinct visitors, built from `events` with duplicates removed by `event_id` and bots left out. Only closed days are built: days that have ended in every timezone (UTC-12 is the last), so no site still receives events for them. Every run (each `rollup-interval`, first that long after startup) builds the closed days after the last built one and recomputes the last 7. A day is built into `events_daily_staging` and swapped in with `REPLACE PARTITION`, so queries never see half a day; a day left without events is dropped. The first and last built day are in the PostgreSQL table `rollup_progress` (`RollupWindow`).
- **Rollup or raw:** totals, daily points and custom events by name read the built days of the range from `events_daily` and the others, such as today and days before the first build, from `events`; hourly points, breakdowns and visitors now read `events`. For one day both give the same numbers. Each day is deduplicated on its own, so an event stored twice on both sides of a midnight counts on both days. Queries learn about newly built days within a minute.
- **Limits:** every query carries `max_execution_time`, `max_rows_to_read` and `max_memory_usage` in its `SETTINGS`. A query over one fails with `QueryTooExpensiveException` (`query_too_expensive`).

| Setting (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.stats.query-timeout` (`OPENMETRICS_STATS_QUERY_TIMEOUT`) | `5s` | Longest run of a query, in whole seconds; keep it below `openmetrics.clickhouse.timeout` |
| `openmetrics.stats.max-rows-to-read` (`OPENMETRICS_STATS_MAX_ROWS_TO_READ`) | `1000000000` | Rows a query may read |
| `openmetrics.stats.max-memory-usage` (`OPENMETRICS_STATS_MAX_MEMORY_USAGE`) | `2GB` | Memory a query may use on the ClickHouse server |
| `openmetrics.stats.rollup-interval` (`OPENMETRICS_STATS_ROLLUP_INTERVAL`) | `1h` | Time between two runs of the rollup job |

Tests: `StatsQueriesTests` (the SQL, bound values, limits, the allow-lists, which days come from the rollup), `StatsRangeTests` (presets on the site's date, custom ranges, retention), `StatsQueriesIntegrationTests` (every metric, interval and dimension, custom events by name and visitors now against a known dataset in ClickHouse, an injection attempt, the row limit), `DailyRollupIntegrationTests` (the rollup gives the raw numbers for the same days, also by event name, built days next to today, a rebuild after deleted events, catching up missed days), `DailyRollupTests` (closed days) and `RoleWiringTests` (queries only in `app`, the job only in `worker`).

## Usage metering

The usage ledger `usage_daily` (V5, ADR 016, ARCHITECTURE section 11.2) is the only basis for billing. `UsageMetering` (worker role, the job `usage-metering`, each `metering-interval`) writes one `metered` row per UTC day, site and environment once the day is closed, 3 hours after it ends; each run meters the last 3 closed days, so days missed while the job did not run are caught up. From the events `received_at` that day, bots left out:

- **billable events**: distinct `event_id`s, except those also received in the hour before the day (a retry across midnight, billed the day before). Late server-side events count on the day they were received;
- **duplicate events**: the other stored copies, plus the retries ingest acknowledged without storing them;
- **rejected events**: from `ingest_daily_counts`.

A row is written only where a count is not zero, and only if the day, site and environment has none yet: a re-run never changes a metered day (the table refuses updates and deletes; corrections are `adjustment` rows). The organization comes from the ingest counts, or from the site. `closeOpenDays(siteId)` meters a site's days without a row up to and including today, for a deletion to call before it removes events; events received later on a day closed this way are not billed.

**Reconciliation:** for each new row, the events ingest counted as stored must match the copies in ClickHouse. A deviation above 0.5% of the larger count is logged as an error and counted in `openmetrics.usage.reconciliation.deviations`.

| Setting | Default | Meaning |
| --- | --- | --- |
| `openmetrics.usage.metering-interval` (`OPENMETRICS_USAGE_METERING_INTERVAL`) | `1h` | Time between two runs of the metering job |

**Usage API** (`UsageController`, app role): `GET /api/v1/organizations/{organization_id}/usage` reads the ledger (`UsageLedger`) for viewers and above. The range is `from` to `to` in UTC dates (default: the current month up to today), at most 366 days; a range that ends before it starts or is longer answers `422 validation_failed`. Only closed days are included: `ledger_complete_through` is the last one (or `null`), and a day a deletion closed early is left out until it would be closed anyway. Every closed day of the range has an entry, zero without ledger rows; days and sites sum metered and adjustment rows over every environment, and a site deleted since has `site_name: null`.

Tests: `UsageApiIntegrationTests` (the API end to end), `UsageControllerTests`, `UsageMeteringIntegrationTests` (billable, duplicate, bot and rejected events, late events and a retry across midnight, a metered day never changes, closing a site's open days, reconciliation), `IngestCountsIntegrationTests` (tracking requests through to the ledger row), `IngestCountsTests`, `UsageMeteringTests` (closed days, the threshold) and `RoleWiringTests` (the job only in `worker`, the API only in `app`).

## Stats API

`StatsController` (app role) serves `GET /api/v1/sites/{site_id}/stats/aggregate`, `/stats/timeseries`, `/stats/breakdown`, `/stats/events` and `/stats/realtime` as in `contracts/openapi.yaml` and `docs/metrics.md`, on the stats queries above.

- **Authorization first:** every request starts with `SiteAccess.readable`, so a site the user may not read is `404` before anything else is looked at.
- **Aggregate:** pageviews, visitors (the sum of daily unique visitors), average daily visitors and custom events over the range; `metrics` picks a subset, by default all. The answer carries the resolved range: preset, local dates, timezone and number of days.
- **Timeseries:** one point per local day (`interval=day`, the default) or local hour (`interval=hour`, ranges of at most 7 days) in the site's timezone, with zeros where there were no events. Hours stop at the current one. Each `start` carries the site's UTC offset at that moment, so on a daylight-saving change the repeated hour appears twice and the skipped hour not at all.
- **Breakdown:** pageviews and visitors per value of one `dimension` (`page`, `referrer`, `source`, `country`, `device`, `browser`, `os`), sorted by visitors, then pageviews, then value; `null` is none or unknown.
- **Custom events by name** (`stats/events`, the Events page): custom events and visitors per event name, sorted by custom events, then visitors, then name.
- **Pages:** breakdowns and events return `limit` rows (1 to 100, default 10) and a `next_cursor` while more follow. The cursor (`RowCursor`) is an opaque offset; a query reads one row more than the page to know whether another follows. Pages end after 10,000 rows, as each page reads every row before it.
- **Visitors now** (`stats/realtime`): distinct visitors with an event in the 5 minutes up to `as_of`.
- **Environment:** sites have only `production` in Phase 1; any other `environment` is `404 not_found`.
- **Cache:** results are kept in process for 10 seconds, keyed by site, environment and the whole query (resolved range, interval, metrics, dimension, page), so a dashboard that asks again shortly reads no ClickHouse rows. Visitors now is kept per site and environment, with the `as_of` of its query.
- **Errors:** an unknown or misplaced query value is `422 validation_failed` with a field error pointing at the parameter (`#/query/range`, …), including values that are not one of the contract's enum values (`StatsQueryConverters` binds them by their contract names), a missing required one such as `dimension` (code `required`) and a cursor that was not issued (`#/query/cursor`); a query over the limits is `422 query_too_expensive`; ClickHouse unavailable is `503 service_unavailable` with `Retry-After: 5`.

Tests: `StatsApiIntegrationTests` (the numbers of a known dataset over HTTP, a metrics subset, the default range, days with zeros, hours with the site's offset, breakdown pages, unknown values, events by name, visitors now, validation errors, other environments and organizations, the cache), `StatsControllerTests` (gap filling, daylight-saving days, hours up to now), `RowCursorTests`, `StatsExceptionHandlerTests` and `TenantIsolationIntegrationTests` (all five stats operations).

## Roles

The same application and image run in one of four roles, set with `openmetrics.role` (environment variable `OPENMETRICS_ROLE`):

| Role | Runs | Modules |
| --- | --- | --- |
| `all` (default) | Every module in one process; the only role used in Phase 1 | all |
| `app` | The Management and Stats API for the dashboard | audit, identity, organizations, privacy, sites, stats, usage |
| `ingest` | The tracking endpoint (`/t/v1`) | ingest, plus sites (tracking keys) and privacy (salts) |
| `worker` | Background jobs (rollups, metering, retention, deletion) | audit, privacy, stats, usage |

An unknown value stops the application at startup. The role is logged once the application is ready.

Scheduled tasks (`@Scheduled`, `SchedulingConfiguration`) run in the roles their component is marked for with `@OnlyInRoles`. A task that must run on one instance at a time runs through `Jobs` (ADR 012): it takes a lock in the PostgreSQL table `shedlock` (V11, [ShedLock](https://github.com/lukas-krecan/ShedLock), timed by the database clock), skips the run if another instance holds it, and logs the outcome and duration of each run with a run id. The lock is released when the run ends and expires after the job's `lockAtMostFor` if an instance dies. Each run is timed in `openmetrics.job.duration` (tags `job`, `outcome` = `success` or `failure`); a failure is logged as an error and the next run starts as planned. Tests: `JobsTests` and `JobsIntegrationTests` (two instances never run a job at once, an expired lock is taken over). The catalogue flush is not a job: each instance writes what it collected.

Each module has one Spring configuration annotated with `@EnabledForRoles(...)` and `@ComponentScan`. The application's own component scan skips module packages (`ModuleComponentsExcludeFilter`), so a module's components (controllers, services) load only through that configuration, in the roles that enable the module. In the `ingest` role, for example, `/api/v1/me` does not exist. The mapping is a stub until the modules have content; `RoleWiringTests` pins it.

## Modules

The backend is a modular monolith (docs/ARCHITECTURE.md, section 5.3). Each module is a direct subpackage of `com.openmetrics` with a `package-info.java` annotated with `@ApplicationModule`:

| Module | Responsibility |
| --- | --- |
| `ingest` | Tracking endpoint (`/t/v1`), protocol validation, abuse controls, enrichment, visitor hashing, event storage (`EventWriter`) |
| `identity` | OIDC resource server, user profile mapping, identity-provider admin integration |
| `organizations` | Organizations, memberships, roles, authorization decisions |
| `teams` | Members of an organization, their roles, invitations by email |
| `sites` | Sites, hostnames, timezones, tracking keys |
| `stats` | Query builder, metric definitions, rollup jobs |
| `usage` | Usage ledger: metering job and reconciliation |
| `privacy` | Retention enforcement, deletion lifecycle, salts |
| `audit` | Audit records |
| `jobs` | Job runner: queue, worker, retries |
| `mail` | Transactional email: templates, delivery through an `email` job ([Email](#email)) |
| `storage` | Object storage: an S3-compatible bucket (SigV4), download links that expire, site prefixes |
| `exports` | Data exports: `export_jobs`, the Management API, the `export` job and the cleanup ([Exports](#exports)) |

Rules, verified by [Spring Modulith](https://spring.io/projects/spring-modulith) in `ModuleBoundaryTests`:

- Public types in a module's package are its published interface. Subpackages are internal: no other module may use them.
- A subpackage annotated with `@NamedInterface` is published under that name: `sites :: tracking-keys` and `privacy :: salts`.
- `ingest` stays extractable: it may only use `sites :: tracking-keys` and `privacy :: salts` (`allowedDependencies`).
- Modules must not depend on each other in a cycle.

`ModuleBoundaryTests` also runs the rules against small fixtures in `src/test/java/com/openmetricsfixtures/boundary`, to show that using another module's internal class, or a module outside `allowedDependencies`, fails the build.

The generated module overview (table and Mermaid diagram) is [docs/modules.md](docs/modules.md). `ModuleDocumentationTests` rewrites it when the modules change, and fails on CI when the committed file is out of date. The same test writes the Spring Modulith PlantUML diagrams and module canvases to `target/spring-modulith-docs`.

To add a module: create the package with a `package-info.java` (`@ApplicationModule`, `@NullMarked`), add a package-private `<Name>Configuration` annotated with `@EnabledForRoles` and `@ComponentScan`, add it to the module lists in `ModuleBoundaryTests` and `RoleWiringTests`, and run `./mvnw test` to regenerate `docs/modules.md`.

## Email

The `mail` module sends transactional email: `Mailer.send(to, EmailTemplate.X, variables)` enqueues an `email` job, which the worker delivers over SMTP with retries, as a plain-text and an HTML part.

- **Templates:** add a constant to `EmailTemplate` (English and German subject, variable names) and two files in `src/main/resources/mail`, `<name>.txt` and `<name>.html` (the HTML goes into `layout.html`), and the same two in German in `mail/de`. Placeholders are `{{name}}`; `EmailTemplatesTests` renders every template in both languages and fails on a placeholder without a variable.
- **Languages:** pass the recipient's `Language` (`Language.of(users.locale)`) to `Mailer.send`, and write variables such as dates and numbers with it (`language.day`, `language.time`, `language.integer`, `language.text(english, german)`). A notification is built with `Notice.localized(..., language -> content)`, so each recipient gets their language.
- **Unsubscribe:** pass an unsubscribe URL for email the recipient did not ask for each time (scheduled reports). It goes into both bodies and the `List-Unsubscribe` headers.
- **Settings:** `spring.mail.*` (`SPRING_MAIL_HOST`, `_PORT`, `_USERNAME`, `_PASSWORD`) for the server, `openmetrics.mail.from`, `reply-to` and `max-attempts`. `pnpm dev:all` sends to the stack's Mailpit (<http://localhost:8025>). Without a host nothing is sent.
- **Checking a server:** set `OPENMETRICS_MAIL_TEST_TO=<address>` and start the backend: it sends a test email. Remove the setting afterwards.

## Scheduled email reports

Owners, admins and editors schedule a standard or custom report by email (`/api/v1/sites/{site_id}/report-schedules`, contract tag *Reports*). The worker (`ReportScheduling`) looks for due schedules every `openmetrics.reports.schedule-interval` (5 minutes) and sends the last day, week or month to every active recipient, once per period. Members get the emails while they are members; other addresses confirm first. The links in the emails point to the web app at `openmetrics.reports.app-url` (`OPENMETRICS_REPORTS_APP_URL`), whose pages call the public operations under `/api/v1/public/`, the API paths that need no access token (`IdentitySecurityConfiguration`). The audit log records `report_schedule.created`, `.updated` and `.deleted`.

**Members and invitations** (`/api/v1/organizations/{organization_id}/members`, `/invitations`, `/leave`, and `/api/v1/invitations/describe` and `/accept`, contract tag *Team*, `Teams`): every member lists the members; owners and admins change roles, remove members, and invite, resend and revoke. Only owners touch owners, nobody gives a role above their own, and the last owner stays (`409 conflict`). The invitation email links to `openmetrics.teams.app-url` (`OPENMETRICS_TEAMS_APP_URL`) with the token in the fragment; only its SHA-256 is stored. An invitation is valid for `openmetrics.teams.invitation-validity` (7 days); an organization has at most `max-open-invitations` (50) open ones. Accepting needs the invited address as the caller's verified email. The worker deletes invitations `ended-retention` (30 days) after they expired, were revoked or accepted. With `openmetrics.identity.admin.token` and `.organization-id` (`OPENMETRICS_IDENTITY_ADMIN_*`), an invited address without a Zitadel account gets one (`ZitadelIdentityProviderAdmin`; [docs/identity.md](../../docs/identity.md), "Invitations"); if Zitadel cannot be reached the invitation is refused with `503`. Tests: `TeamsIntegrationTests`, `ZitadelIdentityProviderAdminTests`, and the Team cases of `TenantIsolationIntegrationTests` and `RoleMatrixIntegrationTests`.

**Creating organizations** (`POST /api/v1/organizations`, `createOrganization`, `OrganizationCreation`): any user creates another organization and becomes its owner; a user owns at most 20 (`409 conflict`), counted with the user's row locked. The Organizations module publishes `OrganizationCreated`, and the Teams module records `organization.created` (`OrganizationCreationAudit`), since Audit depends on Organizations. Tests: `OrganizationsIntegrationTests`; `TenantIsolationIntegrationTests` runs every case with an outsider in two organizations, and `AccountDeletionIntegrationTests` covers a user with several.

**Account security** (#387, C5): owners require two-factor authentication with `PATCH /api/v1/organizations/{id}` (`updateOrganization`, `OrganizationSettings`). `Authorization` then refuses members without a second factor with `403 mfa_required`, asking the identity provider through `SecondFactors` (Identity module, cached 5 minutes for a factor, 10 seconds without); `authorizeWithoutMfa` is for leaving. `/api/v1/me/sessions` lists and ends the user's sessions at the identity provider (`AccountSessions`), only sessions the provider lists as the user's. Both need the identity admin token (`IdentityAdminProperties`): without it requiring is refused with `409` and sessions answer `503`. The Teams module records `organization.mfa_requirement_changed` and `session.ended` (`AccountSecurityAudit`). Tests: `AccountSecurityIntegrationTests` (with a fake identity provider admin), `SecondFactorsTests`, `ZitadelIdentityProviderAdminTests`.

**Plans and usage periods** (#388, C6, C7): the `plans` module's `Entitlements` answers which plan an organization is on (`subscriptions` by UTC day, the default plan before the first one), whether a feature is included and how much of it (`Feature`, `Allowance`); feature gates ask it instead of checking plans, and `PlanChecksTests` keeps it that way. `UsagePeriods` (usage module) sums a calendar month of `usage_daily` per organization, production apart from the other environments, with allowances prorated by the days each plan was in force; `UsageMetering` writes the periods into `usage_periods` after each run and closes a period once its last day is metered, and `getUsage` returns the current one as `current_period`.

**Quotas** (#389, C7): after each metering run `Quotas` moves every organization with usage this period through `normal`, `soft` (`openmetrics.usage.quota.soft-share`, 0.8), `grace` (at the allowance, for `grace-period`, 7 days) and `hard`, per scope (production, other environments), stores the state in `organization_quotas` and emails the owners on each step up (`quota-soft`, `quota-grace`, `quota-hard`, linking to `openmetrics.usage.quota.app-url`, `OPENMETRICS_USAGE_QUOTA_APP_URL`). The tracking endpoint asks `QuotaLookup` (cached 30 seconds) and refuses a hard-limited scope with `429 quota_exceeded` and `Retry-After` until the period ends. `getQuota` returns both states for the banner. Tests: `QuotasTests`, `QuotasIntegrationTests`, `QuotaLookupIntegrationTests`, and the quota cases of `TrackingEndpointIntegrationTests` and `UsageApiIntegrationTests`.

**Billing** (#390, C6): the `billing` module. `getBilling` (viewer) returns the plan, the Stripe subscription's state and the plans checkout offers; `createCheckoutSession` and `createPortalSession` (owner) return Stripe's address; `listInvoices` (owner, #391) returns the 24 most recent Stripe invoices, with links only to Stripe's own HTTPS hosts. Every plan in `getBilling` carries its entitlements for the comparison. `StripeClient` calls Stripe's API with `openmetrics.billing.stripe-secret-key` (API version `2025-03-31.basil`); `StripeEventBody` keeps the webhook's raw body, `StripeSignature` checks it against `stripe-webhook-secret`, and `StripeBilling` records each event in `stripe_events` and syncs the subscription into `billing_subscriptions` and the plan through `Subscriptions`. Billing is off (checkout and portal `409`, webhook `503`) until the secret key, the webhook secret and `openmetrics.billing.prices` (`plan_id:price_id`, comma-separated) are set. The worker deletes event ids after `event-retention` (30 days). Emails: `billing-payment-failed`, `billing-ended`, `billing-trial-ending` (#392; sent through the notifications module). Tests: `BillingIntegrationTests` (against a Stripe stub: the lifecycle from trial to the end, replays, signatures, out-of-date subscriptions, Stripe failing), `StripeSignatureTests`, `BillingPropertiesTests`, `SubscriptionsIntegrationTests`, `QuotaRefreshIntegrationTests`.

**Notifications** (#392, C8): the `notifications` module. Other modules send a `Notice` through `Notifications` (`sendToOwners`, `sendToMembers`, `send`, `sendToAddress`); each recipient gets a cause once (dedupe key), by email and in the app as they chose per kind, and always by both for the required kinds (`usage_hard`, `billing_*`). The quota, billing and team emails go through it. Endpoints of the signed-in user: `listNotifications`, `markNotificationsRead`, `getNotificationSettings`, `updateNotificationSettings`. Alert rules (stats module, Alerts tag): `listAlertRules`, `createAlertRule`, `deleteAlertRule`; the worker's `AlertChecks` checks each rule once a day from 06:00 site time (`openmetrics.alerts.check-interval`, 15 minutes). Settings: `openmetrics.notifications.app-url` (`OPENMETRICS_NOTIFICATIONS_APP_URL`, the links in emails), `retention` (90 days). Emails: `notification`, `billing-trial-ending`. Tests: `NotificationsIntegrationTests`, `AlertRulesIntegrationTests`, `AlertChecksTests`, and the trial-ending step of `BillingIntegrationTests`.

**Admin** (#394, C9): the `admin` module, the Admin API for staff (`contracts/admin-openapi.yaml`, generated into `com.openmetrics.api.admin`). `AdminServer` adds the admin port (`openmetrics.admin.port`, 8090; tests use a random one) and keeps `/internal/` off the public port; `AdminSecurityConfiguration` accepts only access tokens of the staff identity provider (`openmetrics.admin.identity.issuer`, `audience`, `jwk-set-uri`, `roles-claim`, `mfa-methods`) with a second factor and a staff role (`support`, `admin`); `AdminAuditFilter` writes an `admin_audit` row for every call before it runs. Operations: `getStaffMember`, `searchOrganizations`, `getOrganizationAccount`, `listAdminPlans` (support); `createAbuseFlag`, `getSupportOverview` (support); `createPlanOverride`, `revokePlanOverride`, `resolveAbuseFlag`, `createSuspension`, `liftSuspension`, `listAdminAudit` (admin). Overrides live in the plans module (`PlanOverrides`, applied by `Entitlements`). The worker deletes audit rows after `audit-retention` (400 days). Tests: `AdminApiIntegrationTests`, `AdminAuditFilterTests`, `StaffTests`, `PlanOverridesIntegrationTests` and the override cases of `EntitlementsIntegrationTests`. Setup: docs/admin.md.

**Support** (#395, C9): the `support` module (app role). `SupportGrants` lets owners grant staff read-only access to one site or every site for 1 to 168 hours and revoke it (`/api/v1/organizations/{id}/support-access`, contract tag *Support access*); `requireInForce` gates the Admin API's `getSupportOverview`, which records the view (`recordView`, a staff record `support_access.viewed` in the audit log) before `SupportStats` (stats module) reads anything. `Suspensions` suspends and lifts event collection of a site or an organization, notifies the owners (`suspension`, required) and records it; members list them at `/api/v1/organizations/{id}/suspensions`. Ingest learns of a suspension through `TrackingKeyLookup` (`ResolvedTrackingKey.suspended`) and answers `403 ingest_suspended`. Tests: `SupportAccessIntegrationTests` (admin package, both APIs), `SuspensionIngestIntegrationTests`, and the cases of `TenantIsolationIntegrationTests` and `RoleMatrixIntegrationTests`.

## Shared dashboards

Owners and admins create read-only links to a site's dashboard (`/api/v1/sites/{site_id}/shared-links`, contract tag *Sharing*), with the views they share (`traffic`, `sources`, `pages`, `locations`, `devices`, `goals`), an optional password and an optional expiry. A site has at most 50 links.

- **Tokens:** 32 random bytes, returned once when the link is created. `shared_links` stores only their SHA-256 hash, and the password only as a PBKDF2 hash. Revoking deletes the row, so the link answers `404` from the next request.
- **Public operations:** the web app's `/share/{token}` page calls `public/shared-dashboards/describe` and `view` (contract tag *Shared dashboards*) with the token in the body. `view` returns only the link's views of its site's production environment, through the Stats API's own methods and cache (`StatsController.shared`).
- **Passwords:** a correct password answers with a grant (`SharedLinks.grant`), an HMAC of the link and an expiry, keyed with the password hash. The grant works for `openmetrics.sharing.grant-validity` (12 hours) and stops working when the password hash changes or the link is revoked.
- **Limits (per link and process):** `views-per-window` (120) reads and `password-attempts` (10) password checks per `window` (10 minutes), then `429 rate_limited` with `Retry-After`. They are per link because the web server, not the visitor, calls the API.
- **Audit:** `shared_link.created` and `.revoked`.

## Exports

Owners and admins export a site's raw events or sessions of a date range as CSV or Parquet (`/api/v1/sites/{site_id}/exports`, contract tag *Exports*).

- **Running:** the request is stored in `export_jobs` and enqueues an `export` job. The worker counts the rows (more than `openmetrics.exports.max-rows`, 50 million, fails with `too_large`), then ClickHouse writes the file into the bucket with `INSERT INTO FUNCTION s3(...)`. The data never passes through the backend. Properties become JSON text in both formats. A failed attempt overwrites its partial file (`s3_truncate_on_insert`); the last one fails the export with `internal`.
- **Files:** `sites/<site id>/exports/<export id>.<csv|parquet>`, kept for `openmetrics.exports.retention` (7 days) and then deleted by `ExportCleanup`. Site deletion removes everything under `sites/<site id>/` (the `object_storage` store). The API hands out SigV4 presigned links valid for `link-validity` (24 hours), never after the file is gone.
- **Limits:** at most `max-open-per-organization` (2) queued or running exports per organization (`409 conflict`). Without object storage, creating an export answers `409 conflict`.
- **Email:** the requester gets the `export-ready` email with a link (Mail module).
- **Schedules:** `/api/v1/sites/{site_id}/export-schedules`, at most 5 per site (`409 conflict`). `ExportScheduling` runs every `schedule-interval` (5 minutes) in the worker role and turns each due schedule into an export of the last whole day, week (Monday to Sunday) or calendar month before the run day, in the site's timezone (`ExportPeriods`). The next run is at 06:00 local time on the day after the current period ends. A schedule waits while its organization has the most open exports. The export email goes to the schedule's creator.
- **Locally:** `pnpm dev:all` uses the stack's S3 gateway (`object-storage`, <http://localhost:9100>, access key `openmetrics`, secret `openmetrics-dev-secret`, bucket `openmetrics-exports`). Tests run the same gateway in a container (`TestObjectStorage`).

## Imports

Owners and admins import a site's history from a Google Analytics 4 BigQuery export (JSON lines) or a CSV file (`/api/v1/sites/{site_id}/imports`, contract tag *Imports*; the CSV format is in docs-site, "Import data").

- **Upload:** creating an import returns a presigned `PUT` link (`ObjectStorage.uploadLink`, valid for `openmetrics.imports.upload-validity`, 1 hour) whose signature covers the announced size. `start` checks that the file is there with that size and enqueues an `import` job. `ImportCleanup` cancels imports whose link expired before they were started.
- **Running (`ImportRun`):** streams the file, maps each row (`CsvRows`, `Ga4Rows`, then `ingest.EventImports`), checks its date (within retention, not after today, before the first tracked day of the environment, outside earlier imports) and stages valid rows in ClickHouse `import_staging` (`ImportStaging`). Only if no row is bad are they copied into `events` with `import_id`; then the imported days' rollups are rebuilt. A failed import keeps its first 100 bad rows (`row_errors`) and adds nothing. The job exists only where object storage is configured.
- **Limits:** `max-file-bytes` (512 MiB), `max-rows` (10 million), `max-open-per-organization` (1).
- **Deletion:** `import_jobs` rows go with the site; `import_staging` is in `ClickHouseSiteData.TABLES` and `RetentionEnforcement.TABLES`; files lie under `sites/<site id>/`.

## Audit records

A module records an action with the audit module's published interface:

```java
auditLog.record(Actor.user(userId), "site.created", Target.of(organizationId, "site", siteId), Map.of("timezone", timezone));
```

- **Same transaction:** `record` runs only inside the caller's transaction (`Propagation.MANDATORY`). Without one, it throws `IllegalTransactionStateException`. So a record exists exactly when the change it describes was committed, and a rolled-back change leaves none.
- **Actor:** `Actor.user(id)`, `Actor.staff(id)` or `Actor.system()` for scheduled tasks.
- **Target:** the resource and the organization it belongs to, or `null` for actions outside an organization.
- **Action:** dotted, lowercase and in the past tense, for example `tracking_key.rotated`. The format is checked before anything is written.
- **Details:** must not contain personal data, IP addresses or secrets. Audit records outlive the resources they describe, so site names and hostnames are left out too.
- **Stored with each record:** the request's `X-Request-Id` and the transaction's time.
- **Append-only:** rows in `audit_log` are never updated (a trigger refuses it).
- **Repeated actions:** `recordOnce(actor, action, target, details, within)` writes a record unless the same actor took the action on the same target within `within`. It serializes concurrent calls with a transaction-scoped advisory lock. It is meant for actions that repeat while their effect lasts: a download link handed out on every read of an export is recorded once per user and export while a link stays valid.

| Action | Target | Details | Recorded by |
| --- | --- | --- | --- |
| `site.created` | `site` | `timezone` | `sites` |
| `site.timezone_changed` | `site` | `from`, `to`, `effective_at` | `sites` |
| `tracking_key.rotated` | `site` | `environment`, `previous_key_grace_hours` (never the keys) | `sites` |
| `deletion_request.created` | `deletion_request` | `scope`, `site_id`, `delete_by` | `privacy` (`DeletionRequests`, so every deletion request is recorded, whoever makes it) |
| `deletion_request.status_changed` | `deletion_request` | `from`, `to` | `privacy` (`DeletionRequests.move`, for every state change; the actor is the system for the jobs) |
| `export.requested` | `site` | `export_id`, `dataset`, `format`, and `schedule_id` for a scheduled export (actor: the system) | `exports` |
| `export.cancelled` | `site` | `export_id` | `exports` (an open export cancelled through the API) |
| `export.deleted` | `site` | `export_id` | `exports` (a ready file deleted through the API before it expired) |
| `export.succeeded` | `export` | `site_id`, `rows` (actor: the system) | `exports` (`ExportRun`, with the file) |
| `export.failed` | `export` | `site_id`, `error` (actor: the system) | `exports` (`ExportRun`: too large, or the last attempt failed) |
| `export.link_issued` | `export` | `site_id` | `exports` (`recordOnce` when a read returns a download link, at most once per user and export per link validity) |
| `export_schedule.created` | `site` | `schedule_id`, `frequency` | `exports` |
| `export_schedule.deleted` | `site` | `schedule_id` | `exports` |
| `import.created` | `site` | `import_id`, `source`, `environment` | `imports` |
| `import.started` | `site` | `import_id` | `imports` |
| `import.cancelled` | `site` | `import_id` | `imports` |
| `import.succeeded` | `site` | `import_id`, `imported_rows` (actor: the system) | `imports` |
| `import.failed` | `site` | `import_id`, `error` (actor: the system) | `imports` (`ImportRun`) |

The rows above are a selection: retention and privacy settings, environments, API keys, schemas, goals, funnels, segments, custom reports and annotations are recorded too. The web app has a label for every action, and `apps/web/src/components/settings/audit/action-labels.test.ts` fails when a new action has none.

**Reading the audit log:** `listAuditRecords` (`GET /api/v1/organizations/{id}/audit-log`, `AuditLogController`, `app` role) returns an organization's records newest first, to owners and admins (`OrganizationRole.canReadAuditLog`). Viewers get `403`; members of other organizations get `404`. It filters by `action` (an action, or its first part for all of its actions), `target_type`, `target_id`, `actor_id` and a `from`/`to` time range. Pages are sorted by ID, which is a UUIDv7 and so follows the order of writing. The cursor is the last ID of the previous page, read through the index `audit_log (organization_id, id DESC)` (V37). The actor's name is the user's display name or email, read when the list is requested; it is null for the system, staff and deleted accounts. Tests: `AuditLogApiIntegrationTests`, `AuditLogIntegrationTests` (`recordOnce`), and a case in `TenantIsolationIntegrationTests`.

`DeletionRequests` loads only in the `app` and `worker` roles, the roles where the audit module runs. The ingest role never requests deletions.

## Health

Only the health endpoint is exposed:

- `/actuator/health`: overall status (`UP` when the application is ready);
- `/actuator/health/liveness` and `/actuator/health/readiness`: probes for container orchestration.

## Container image

The multi-stage [`Dockerfile`](Dockerfile) builds the jar on a JDK image and runs it on a JRE (Alpine) image as an unprivileged user, with the jar split into layers so dependency layers are reused between builds. The build context is the repository root, because the build generates the API interfaces from `contracts/` and packages the migrations from `db/`; `Dockerfile.dockerignore` keeps the context to the files the build needs.

The container needs PostgreSQL and ClickHouse (`SPRING_DATASOURCE_URL`, `OPENMETRICS_CLICKHOUSE_URL` and the credentials), and in the `app` and `all` roles the identity provider (`OPENMETRICS_IDENTITY_ISSUER`, `OPENMETRICS_IDENTITY_AUDIENCE`). `scripts/smoke-test.sh` starts both from the local stack, runs the image on the stack's network and waits until it reports UP with the migrations applied.

```bash
docker build -f Dockerfile -t openmetrics-backend ../..
docker run -p 8080:8080 -e OPENMETRICS_ROLE=all openmetrics-backend
scripts/smoke-test.sh openmetrics-backend all   # against the local stack: waits for UP and the migrations, as CI does
```

The image has a `HEALTHCHECK` on the liveness probe. Base images are pinned by digest.

**Country database:** the image contains [DB-IP Country Lite](https://db-ip.com/db/lite.php) at `/app/geoip/dbip-country-lite.mmdb` and sets `OPENMETRICS_INGEST_GEOIP_DATABASE` to it. The release and the SHA-256 of the download are pinned in the `Dockerfile` (`DBIP_RELEASE`, `DBIP_SHA256`), so a build fails if the file changes. DB-IP publishes a new release each month; to update, change both arguments and run `pnpm geoip:download`, which reads them and fetches the same file into `geoip/` (ignored by git) for local runs; `pnpm dev:all` passes it to the backend. The database is licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/): pages that show country data link to https://db-ip.com ("IP Geolocation by DB-IP"), as the dashboard's country card does.
