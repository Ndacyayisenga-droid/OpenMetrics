# Admin API and console

Staff look up customers, give plan and limit overrides, flag abuse, suspend event collection and, with the customer's
consent, read a site's analytics through the Admin API
(`contracts/admin-openapi.yaml`, `/internal/admin/v1`) and the admin console (`apps/admin`). See
docs/ARCHITECTURE.md feature C9 and sections 10.1 and 15, and the [security review](security-review.md).

## What protects it

- **Network.** The backend serves the Admin API only on its admin port (`OPENMETRICS_ADMIN_PORT`, 8090). The public
  reverse proxy must never route that port, and on the public port every `/internal/` path answers `404`. The console
  runs on its own host on the private network (a VPN or an SSH tunnel), never under the customer app's domain.
- **Staff identity.** A separate OIDC client in a separate Zitadel project for staff. The backend accepts only access
  tokens with that project's audience, so a customer's token never works, and the customers' client never gets staff
  roles.
- **Second factor.** Every token needs a second factor in its `amr` claim (`mfa`, `otp`, `u2f`, `hwk` or `user` by
  default, `OPENMETRICS_ADMIN_IDENTITY_MFA_METHODS`); without one the API answers `403 mfa_required`.
- **Roles.** `support` looks up organizations, flags abuse, cancels account deletions and views analytics the customer
  granted; `admin` also gives
  and revokes overrides, resolves flags, suspends and lifts, and reads the audit. Roles come from the token's project roles (`OPENMETRICS_ADMIN_IDENTITY_ROLES_CLAIM`).
- **Audit.** Every call, also a refused one, is a row in `admin_audit`, written before the call runs. Writes need a
  reason. Rows are kept 400 days (`OPENMETRICS_ADMIN_AUDIT_RETENTION`).
- **Rate limits.** Each staff member may send 120 requests a minute (`OPENMETRICS_ADMIN_RATE_LIMIT_PER_MINUTE`,
  counted per backend process); further requests answer `429 rate_limited` with `Retry-After` and are audited too.
- **Analytics only with consent.** The lookup shows account metadata only. A site's analytics
  (`GET /organizations/{id}/sites/{site_id}/overview`) answer only while an owner's support access grant covers the
  site (`403 support_access_required` otherwise; owners grant it in Settings → General for at most seven days and can
  revoke it). Every view is recorded before anything is read, in `admin_audit` and as `support_access.viewed` in the
  customer's audit log, where the staff member appears as a stable ID derived from their subject.
- **Suspensions.** Admins suspend the event collection of a site or of a whole organization with a reason (staff only)
  and a notice the owners get by notification and email; ingest answers `403 ingest_suspended` within a minute (the
  tracking-key cache). Lifting notifies the owners again. Signing in, reading, exporting and deleting data keep
  working.
- **Account deletions.** A member whose account deletion is still in its grace period (24 hours,
  `OPENMETRICS_PRIVACY_ACCOUNT_DELETION_GRACE_PERIOD`) shows "Can be cancelled until …" in the organization's member
  list. Support cancels it there with a reason when the user asks to keep the account
  (`POST /account-deletions/{request_id}/cancel`): the request is cancelled, the account unblocked, and the customer's
  audit log records `deletion_request.status_changed` with the staff member's ID. Once the grace period has passed and
  the account's sites are being deleted, the API answers `409 conflict`. Until the console is deployed (entry 98 of
  issues.md), `db/runbooks/cancel-account-deletion.sql` does the same with `psql`.

## Setting up the staff identity provider

1. In Zitadel, create a project for staff (for example `openmetrics-staff`) with the roles `support` and `admin`, and
   turn on "Assert roles on authentication".
2. Add a web application (code flow, client secret) with the redirect URI
   `https://<console-host>/api/auth/callback/zitadel` and access tokens of type JWT.
3. Require a second factor for staff: a login policy for the staff organization with MFA required. Make sure the
   access token carries `amr` (an Action that copies the authentication methods into the token if your Zitadel
   version leaves them out of JWT access tokens).
4. Grant each staff member one role.

## Configuration

Backend (`OPENMETRICS_ADMIN_...`):

| Variable | Meaning |
| --- | --- |
| `OPENMETRICS_ADMIN_PORT` | The admin port, 8090 |
| `OPENMETRICS_ADMIN_IDENTITY_ISSUER` | The staff identity provider's issuer |
| `OPENMETRICS_ADMIN_IDENTITY_AUDIENCE` | The staff project's ID; without it every token is refused |
| `OPENMETRICS_ADMIN_IDENTITY_JWK_SET_URI` | Optional, if discovery from the issuer does not find the keys |
| `OPENMETRICS_ADMIN_IDENTITY_ROLES_CLAIM` | `urn:zitadel:iam:org:project:roles` by default |
| `OPENMETRICS_ADMIN_IDENTITY_MFA_METHODS` | The `amr` values that count as a second factor |
| `OPENMETRICS_ADMIN_AUDIT_RETENTION` | How long audit rows are kept, 400 days |
| `OPENMETRICS_ADMIN_RATE_LIMIT_PER_MINUTE` | Requests one staff member may send a minute, 120 |

Console (`apps/admin`):

| Variable | Meaning |
| --- | --- |
| `ADMIN_API_URL` | The backend's admin port on the private network, for example `http://backend:8090` |
| `ADMIN_ZITADEL_ISSUER`, `ADMIN_ZITADEL_ID`, `ADMIN_ZITADEL_SECRET` | The staff OIDC client |
| `AUTH_SECRET` | Encrypts the session cookie; its own, not the web app's |
| `AUTH_URL` | The console's own address, for example `https://admin.internal.example` |

Staff sessions last eight hours at most and have no refresh token: when the access token expires, staff sign in
again.

## Trying it locally

`pnpm --filter @openmetrics/admin dev` starts the console on port 3100 in fixture mode: no sign-in and no backend, an
example organization held in memory. Fixture mode is refused when `ADMIN_ZITADEL_ISSUER` is set.
