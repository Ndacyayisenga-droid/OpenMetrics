# Security review before launch

The review that docs/ARCHITECTURE.md section 15.3 asks for in Phase 5. It covers staff access (identities, second
factor, time limits, audit and rate limits) and how every secret is rotated. It was written on 28 December 2026 from
the code and the deployment files, for #403. The external penetration test is the second half of that issue. It
is not done yet (below, "Penetration test").

Read it together with [admin.md](admin.md) (the Admin API and console), [identity.md](identity.md) (customer
sign-in), [runbooks.md](runbooks.md) ("A secret leaked, or someone got in who should not have") and
[supply-chain.md](supply-chain.md).

## Staff access

| Control | How it works | Where it is tested |
| --- | --- | --- |
| Separate identities | Staff sign in through their own Zitadel project and OIDC client. The Admin API accepts only access tokens with that project's audience, so a customer's token never works, and an ID token is refused too. | `AdminApiIntegrationTests` (Access) |
| Separate network | The Admin API is served only on the admin port (8090), which the public proxy never routes. On the public port every `/internal/` path answers `404`. The console runs on the private network. | `AdminApiIntegrationTests` (Network) |
| Second factor | Every staff token needs a second factor in `amr`. Without one the API answers `403 mfa_required`. Customers' owners can require MFA for their organization (strict mode). | `AdminApiIntegrationTests`, `AccountSecurityIntegrationTests` |
| Roles | `support` reads, and `admin` also writes and reads the audit. Each operation lists its roles (`OnlyInRoles`), and a token without a staff role is refused. | `AdminApiIntegrationTests` (Access, Overrides) |
| Time limits | A staff session lasts eight hours at most and has no refresh token. A customer's support access grant lasts seven days at most, can be revoked, and is checked on every call. | `SupportAccessIntegrationTests` |
| Audit | Every call, including refused and rate-limited calls, becomes an `admin_audit` row before the call runs. The row records the staff subject, path, status and reason, and is kept 400 days. Viewing a customer's analytics is also recorded in the customer's own audit log. | `AdminApiIntegrationTests` (Audit, RateLimits), `AdminAuditFilterTests` |
| Rate limits | Since this review, each staff member may send 120 requests a minute (`OPENMETRICS_ADMIN_RATE_LIMIT_PER_MINUTE`). Further requests get `429 rate_limited` with `Retry-After`. This caps how much a stolen staff session can read before someone notices. | `StaffRateLimiterTests`, `AdminApiIntegrationTests` (RateLimits) |

### Findings

1. **Fixed: the Admin API had no rate limit.** docs/ARCHITECTURE.md section 10.1 asks for limits per staff user, but
   there were none. This review adds the limit described above, together with the contract's `429` responses.
2. **Accepted: removing a staff member takes effect when their access token expires.** The Admin API checks tokens
   without calling Zitadel, so a token that was already issued keeps working until it expires. Keep the staff project's
   access-token lifetime short in Zitadel. When someone leaves, deactivate them in Zitadel. To stop a session
   immediately, change the staff project's audience, which signs every staff member out.
3. **Accepted: the rate limit is counted per process.** With several backend replicas a staff member could send that
   many requests to each replica. Production runs one backend. Revisit this when it runs more.
4. **Accepted: the Zitadel bootstrap tokens do not expire.** The first deployment creates personal access tokens for
   the login UI and the setup job (`login-client.pat`, `setup.pat`), dated to 2099. They live only in the bootstrap
   volume on the server, and the login UI needs its token all the time. To rotate them, see the table below.

## Secrets and their rotation

The secrets of a deployment are set in Coolify, or in `/etc/openmetrics/prod.env` for the plain Compose deployment.
They are never kept in the repository. GitHub's secret scanning with push protection is on.

| Secret | Where it lives | How to rotate | Effect of rotating |
| --- | --- | --- | --- |
| `POSTGRES_PASSWORD` (`SERVICE_PASSWORD_POSTGRES`) | Coolify or `prod.env` | `ALTER ROLE … PASSWORD` in Postgres, set the new value, redeploy | A short restart of the backend |
| `CLICKHOUSE_PASSWORD` (`SERVICE_PASSWORD_CLICKHOUSE`) | Coolify or `prod.env` | Change the user's password in ClickHouse, set the new value, redeploy | A short restart of the backend |
| Zitadel database password and master key (`SERVICE_PASSWORD_ZITADELDB`, `SERVICE_PASSWORD_ZITADELMASTERKEY`) | Coolify | Database password: as for Postgres. The master key encrypts Zitadel's stored secrets and cannot simply be changed. Treat a leak as a reason to rebuild the instance. | Master key: a new Zitadel instance |
| Web app client secret (`AUTH_ZITADEL_SECRET`) | Bootstrap volume (Coolify) or `prod.env` | Run the setup again with `ROTATE_SECRET=1` ([identity.md](identity.md)) | The old secret stops working at once |
| Session cookie keys (`AUTH_SECRET` of the web app and, separately, of the console) | Bootstrap volume or `prod.env`; console environment | Generate a new value (`openssl rand -base64 32`), redeploy | Every user, or every staff member, is signed out |
| Staff OIDC client (`ADMIN_ZITADEL_SECRET`) | Console environment | Create a new client secret in the staff project, set it, restart the console | Staff sign in again |
| Zitadel bootstrap tokens (`login-client.pat`, `setup.pat`) | Bootstrap volume | Create a new token for the machine user in the Zitadel console, replace the file, restart the login UI, delete the old token | None if done in that order |
| Zitadel admin token (`ZITADEL_ADMIN_TOKEN`, invites) | Coolify | Create a new token for the service user, set it, redeploy, delete the old one | Invitations fail until it is set |
| Email (`SMTP_PASSWORD`) | Coolify or `prod.env` | Create a new SMTP key at the provider, set it, redeploy, delete the old key | Emails queue until it is set |
| Email webhook (`MAIL_WEBHOOK_TOKEN`) | Coolify | Set a new value, then update the provider's webhook header | Events are refused in between, and the provider retries them |
| Stripe (`STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`) | Coolify or `prod.env` | Roll the key in Stripe's dashboard. For the webhook secret, roll the endpoint's signing secret. Set the new value and redeploy. | Stripe keeps the old key valid for the time you choose |
| Object storage (`EXPORTS_S3_*`, `BACKUP_S3_*`) | Coolify or `prod.env` | Create a new access key at the provider, set it, redeploy, delete the old key | Exports or uploads fail until it is set |
| Backup key (age private key) | Password manager and a second safe place, never on the server | Create a new key pair, set the new `BACKUP_AGE_RECIPIENT`. Keep the old private key as long as backups made with it are kept. | New backups use the new key |
| Grafana and Mailpit passwords (`SERVICE_PASSWORD_GRAFANA`, `SERVICE_PASSWORD_MAILPIT`) | Coolify | Set a new value, redeploy | Sign in again |
| Deploy credentials (`COOLIFY_TOKEN`, `PRODUCTION_SSH_KEY`) | GitHub Actions secrets | Create a new token or key pair, set the secret, revoke the old one | Deploys fail until it is set |
| Customer secret API keys | Hashed in Postgres, owned by the customer | The customer rotates or revokes the key on the Developers page | Only that customer's key |

## Penetration test

An external tester should test the app, the Management API, ingest and the admin console before launch. Choosing and
contracting the tester is the owner's job (issues.md, entry 111). Record the report's summary here, along with what was
fixed or accepted, and the reason for each. #403 stays open until then.

| Date | Tester | Scope | Findings | Status |
| --- | --- | --- | --- | --- |
| Not run yet | | | | |
