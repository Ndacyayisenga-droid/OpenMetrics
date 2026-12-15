# Left-out and newly discovered work

Gaps found while working on issues, that no GitHub issue covers yet. Each entry says where it came from and when it is due. When an entry gets its own GitHub issue, link it here; when it is done, remove it.

## Open

| # | What | Found in | Due |
| --- | --- | --- | --- |
| 2 | **Deletion tasks are not created.** `DELETE /api/v1/sites/{id}` records the deletion request (status `requested`) and hides the site at once, but creates no `deletion_tasks` rows. The deletion job should schedule one task per store (PostgreSQL, ClickHouse, query cache, object storage) and move the request through its statuses. `GET /api/v1/deletion-requests/{id}`, the target of the `Location` header, does not exist yet. | #39 (sites) | With the deletion lifecycle in the privacy module, after scheduled tasks with a database lock (#56) |
| 3 | **Unknown members in request bodies are ignored.** The contract rejects them with `422 validation_failed` so that typing mistakes do not pass silently; Jackson currently ignores them. This is one global setting (fail on unknown properties) plus a mapping of the error to `validation_failed` with a pointer to the member. | #39 (sites) | Soon: small, and it affects every write endpoint |
| 4 | **`X-Request-Id` and `request_id` are missing.** The contract says every response carries `X-Request-Id` and error bodies repeat it as `request_id`. Neither exists yet, and the audit log's `request_id` column stays empty. | #37 (web API client) | Before the tenant-isolation suite (#43), which checks error bodies |
| 5 | **The `errors` array of schema violations is empty.** Contract violations caught by bean validation (for example a hostname with a scheme) answer `422 validation_failed` without the `errors` entries; rules checked by the modules already list each field. | #39 (sites) | Together with entry 3 |
| 6 | **"Build argument" wording for `BACKEND_URL`.** ARCHITECTURE and ADR 002 call `BACKEND_URL` a build argument; it is a runtime setting. | #37 (web API client) | Any docs pass |
| 7 | **The sign-up password step says "Create your Zitadel account".** Zitadel's login UI does not apply the custom text on that step; the first sign-up step shows ours. | Staging setup (#171) | Cosmetic; when Zitadel is upgraded or before public sign-up |
| 8 | **ClickHouse runs in ClickHouse Cloud for staging.** The staging VM's CPU lacks SSE4.2. The trial ends around 2027-01-14: by then the provider changes the CPU type (then move ClickHouse back, see `docs/staging.md`) or a payment method is added. | Staging setup (#171) | Before 2027-01-14 |
| 9 | **No managed Zitadel instance.** #34 was closed with staging as the cloud environment; the managed Zitadel for production is still to be set up. | #34 | With the production setup |
| 10 | **The Websites cards no longer show the events of this month.** The count came from `GET /organizations/{id}/usage`, which the backend does not have yet; #41 dropped it from the cards instead of failing the page. | #41 (Websites page) | With the usage API and the Billing & Usage page (#66, #67): add the count back to each card |
| 11 | **The date range menu stays open after choosing a range.** Base UI radio items do not close their menu unless `closeOnClick` is set; #41 set it for the site picker only. | #41 (Websites page) | When the range moves into the URL (#62) |
