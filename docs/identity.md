# Identity provider setup

Open Metrics signs users in through **Zitadel** with standard OIDC ([ADR 010](adr/010-identity-provider.md), [ARCHITECTURE.md](ARCHITECTURE.md) section 5.6). Zitadel owns passwords, passkeys, MFA, email verification and password reset. Open Metrics keeps the user's profile, memberships and roles in PostgreSQL (`users`, `memberships`).

| Environment | Zitadel | Set up by |
| --- | --- | --- |
| Local development and CI | Container in `deploy/docker-compose.yml`, at http://localhost:8081 | `pnpm identity:setup` (also run by `pnpm dev:all` and by the CI stack job) |
| Staging | Container in `deploy/docker-compose.staging.yml`, at https://auth.staging.open-metrics.com | The `zitadel-setup` service on every deployment ([staging.md](staging.md)) |
| Cloud | Managed Zitadel instance | The same script against the cloud instance, plus the one-off console steps below. **Not set up yet** |

## What is configured

`deploy/zitadel/setup.mjs` creates or updates the following. Running it again changes nothing unless something drifted.

| Item | Setting | Why |
| --- | --- | --- |
| Project `OpenMetrics` | Its ID is the **API audience** | The backend accepts access tokens only if their `aud` contains the project ID |
| OIDC application `web` | Web application, Authorization Code with **PKCE** and a client secret (confidential client, `client_secret_basic`); refresh tokens; **JWT access tokens**; user info in the ID token | The Next.js BFF signs users in on the server ([ADR 002](adr/002-nextjs-bff.md)); JWT access tokens let the backend validate them with Zitadel's JWKS instead of calling introspection |
| Redirect URIs | `${WEB_URL}/api/auth/callback/zitadel`; after logout `${WEB_URL}/`. Development mode (allows `http://`) only when `WEB_URL` starts with `http://` | Auth.js callback path for the Zitadel provider |
| Login policy (organization) | Self-registration, username and password, passkeys allowed, second factors TOTP and security keys (U2F), password reset shown, MFA not forced, unknown usernames not revealed | Phase 1 sign-in requirements (section 5.6) |
| Email verification | Required before sign-in completes: Zitadel emails a code, and the login UI asks for it (`EMAIL_VERIFICATION=true` on the login container) | No account works with an unverified address |
| Branding | Dashboard colours (primary `#8b5cf6`, background `#f6f7fb`, text `#2b3142`, warning `#dc2626`, with dark variants), no Zitadel watermark | Users stay in the Open Metrics look |
| Login texts (English) | "Sign in to Open Metrics", "Create your Open Metrics account." instead of the texts naming Zitadel | Same |

The script writes these values to `apps/web/.env.local` (git-ignored, mode `600`):

| Variable | Used by |
| --- | --- |
| `AUTH_ZITADEL_ISSUER` | Web app (Auth.js) and backend (token issuer) |
| `AUTH_ZITADEL_ID`, `AUTH_ZITADEL_SECRET` | Web app: the OIDC client |
| `AUTH_ZITADEL_PROJECT_ID` | Backend: the expected audience |
| `AUTH_SECRET` | Web app: encrypts the Auth.js session cookie; generated once |

`pnpm dev:all` passes `AUTH_ZITADEL_PROJECT_ID` to the backend as `OPENMETRICS_IDENTITY_AUDIENCE`.

## Web app

The web app is the BFF ([ADR 002](adr/002-nextjs-bff.md)): Auth.js signs users in with OpenID Connect (authorization code with PKCE and the client secret) and keeps the session in an **encrypted, HTTP-only cookie** (`authjs.session-token`, `__Secure-` on HTTPS, `SameSite=Lax`, a week without activity). Browser JavaScript can read no token: the cookie is HTTP-only, and the session that pages and `/api/auth/session` see contains only name, email and expiry.

| Piece | Where | What it does |
| --- | --- | --- |
| Auth.js configuration | `apps/web/src/auth.ts` | Zitadel provider (`openid profile email offline_access`); keeps access, refresh and ID token in the cookie, and the `picture` claim for the avatar (shown only when Zitadel serves it, `src/lib/auth/picture.ts`; the CSP allows images from the issuer's origin) |
| Route protection and refresh | `apps/web/src/proxy.ts` | Sends signed-out users to `/login?callbackUrl=…`; refreshes the access token 60 s before it expires and stores the new cookie |
| Sign-in page | `/login` (`app/(auth)/login`) | One button that starts the sign-in on Zitadel's hosted page; explains an expired session |
| Sign-out | account menu in the top bar | Deletes the cookie, revokes the refresh token, and ends the Zitadel session (`end_session` with `id_token_hint`), then returns to `/login` |
| Access token for the backend | `getAccessToken()` in `src/lib/auth/session.ts` | Server only; the API client wrapper (`src/lib/api/backend.ts`) sends it with every backend call, and a 401 from the backend sends the user to sign in again |

**Why the refresh happens in the proxy:** Zitadel rotates refresh tokens, and a used refresh token is rejected. The proxy is the only place that can both store the new cookie and pass the new token to the page rendered in the same request, and parallel requests share one refresh. With several web app instances behind a load balancer, two instances could still refresh the same session at once and sign the user out; route a session to one instance or add a shared lock when the web app is scaled out.

**Sign-in modes** (`src/lib/auth/mode.ts`):

| Mode | When | Effect |
| --- | --- | --- |
| Identity provider | `AUTH_ZITADEL_ISSUER`, `AUTH_ZITADEL_ID` and `AUTH_ZITADEL_SECRET` are set (`pnpm identity:setup`, `pnpm dev:all`) | Real sign-in with Zitadel |
| Fixtures | No identity provider and `API_MOCKING=enabled` (`pnpm dev` on a fresh clone, unit tests), or `AUTH_MOCKING=enabled` (Playwright) | Everyone is the contract's example user; sign-in and sign-out work with a cookie, so the flow can be tested without Zitadel. Refused without `API_MOCKING`, so it never reaches real data |
| Neither | Production without configuration | The web app refuses to serve pages and says what is missing |

In production (`next start`) Auth.js also needs `AUTH_URL` (the public URL, for example `https://app.open-metrics.com`), or `AUTH_TRUST_HOST=true` behind a proxy that sets the `Host` header. Locally, `pnpm start` with the identity provider needs `AUTH_TRUST_HOST=true`; `pnpm dev` needs neither.

## Backend

The backend is an OIDC resource server for `/api/**` (`identity/IdentitySecurityConfiguration`). It accepts a request only with a JWT access token that is signed by a key from the provider's JWKS, has the configured issuer and contains the configured audience in `aud`, and has not expired. ID tokens are refused as well: Zitadel signs them with the same key and puts the project ID in their `aud` too, so the backend recognizes them by the claims only ID tokens carry (`azp`, `at_hash`, `c_hash`, `nonce`). Anything else, including a public tracking key sent as a bearer token, gets `401 unauthenticated` as problem details with `WWW-Authenticate: Bearer`. `TenantIsolationIntegrationTests` sends a valid tracking key to every operation of `contracts/openapi.yaml` and expects this answer. The signing keys are fetched on the first request, so the backend starts while Zitadel is still unreachable.

| Property (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.identity.issuer` (`OPENMETRICS_IDENTITY_ISSUER`) | `http://localhost:8081` | Expected `iss`; the keys are discovered from its OpenID configuration |
| `openmetrics.identity.audience` (`OPENMETRICS_IDENTITY_AUDIENCE`) | empty | Expected `aud`: the project ID. While it is empty, every token is refused and a warning is logged |
| `openmetrics.identity.jwk-set-uri` | discovered | Skips discovery, for example in tests |
| `openmetrics.identity.userinfo-uri` | `<issuer>/oidc/v1/userinfo` | Where email, name and locale come from (Zitadel access tokens do not carry them) |
| `openmetrics.identity.account-management-url` | `<issuer>/ui/console/users/me` | Returned as `account_management_url` by `GET /api/v1/me` |
| `openmetrics.identity.profile-refresh-interval` | `1h` | How long a stored profile is used before email and name are refreshed from userinfo |

The user is identified by the token's `iss` and `sub` (`users.idp_issuer`, `users.idp_subject`). On the first request the backend calls userinfo with the token and creates the profile; the locale is taken from the provider only then, because users choose the dashboard language in Open Metrics later. If userinfo fails when a stored profile exists, the stored profile is used; without one, the request gets `503 service_unavailable`.

**Organizations:** creating the profile also creates the user's **personal organization**, in the same transaction, named after the user and with the user as `owner` (in Phase 1 every user has exactly one). Memberships and roles in PostgreSQL decide what the user may do: the `organizations` module's `Authorization` checks them before any data access. A user who is not a member of an organization gets `404`, never `403`, so organizations of others cannot be discovered.

**Idempotency keys:** writes (`POST`, `PUT`, `PATCH`, `DELETE` under `/api/v1/`) that carry an `Idempotency-Key` header go through `identity/IdempotencyFilter`, after authentication. The key is claimed for the user in `idempotency_keys` before the request runs, and the response is stored when it finishes. The same user repeating the same request (method, path, query and body byte for byte) with the key within 24 hours gets the stored response with `Idempotency-Replayed: true`, and nothing changes. The key for a different request gets `422 idempotency_key_reused`; a repeat while the first request runs gets `409 idempotency_key_in_use` and may be sent again with the same key. Server errors and `429` are not stored, so the request can be retried with the same key; a claim whose request never finished is given up after 5 minutes. Keys are deleted with the user.

**Email verification is enforced by the backend too:** if userinfo does not report `email_verified: true`, the request gets `403 forbidden`. The hosted login already requires verification; the backend check covers a login configuration that does not.

**Account deletion:** Settings → General links to the provider's account page (`account_management_url`) for password, passkeys and two-factor authentication, and deletes the account after a confirmation (`DELETE /api/v1/me`, then sign-out). The backend blocks the account at once (`users.disabled_at`): every later request gets `403 account_disabled`, and the dashboard's error page offers only sign-out. After a 24-hour grace period, in which support can cancel it, the account and the organizations it is the only member of are deleted through the deletion lifecycle (`services/backend/README.md`, "Deletion lifecycle"). The Zitadel user is not deleted yet (`issues.md` entry 24), so signing in again later starts a new, empty account.

## Local setup

```bash
pnpm stack:up          # or pnpm dev:all, which also runs the next step
pnpm identity:setup
```

The script reads the token of the machine user `openmetrics-setup`, which Zitadel creates on its first start (`deploy/docker-compose.yml`, written to the `zitadel-bootstrap` volume). Emails go to Mailpit at http://localhost:8025.

### Try it

1. Start the web app (`pnpm dev:all`, or `pnpm dev` after `pnpm identity:setup`), open http://localhost:3000 and click **Continue to sign in**.
2. Click **Register new user**, enter a name and an email address, choose **Password** (or **Passkey**) and set it.
3. Open Mailpit, copy the code from the "Verify email" message, and enter it.
4. You are back on the dashboard, with your name in the top bar.
5. Open the account menu and click **Sign out**: you land on the sign-in page, and Zitadel asks for the password again. **Reset Password** on the password page sends a reset email to Mailpit.

This flow was tested end to end against the local Zitadel: sign-up with email verification, the return to the page asked for, the cookie (HTTP-only, no token in the page, storage or `/api/auth/session`), a forced refresh (new access and refresh token stored, the old refresh token rejected), three parallel requests sharing one refresh, and sign-out (cookie deleted, refresh token revoked, Zitadel session ended). The ID token has `email_verified: true`, and the access token is a JWT whose `aud` contains the project ID.

The Zitadel console is at http://localhost:8081/ui/console (`admin@openmetrics.localhost` / `Password1!`), for example to look at users or the `web` application.

### Options

| Variable | Default | Effect |
| --- | --- | --- |
| `ZITADEL_URL` | `http://localhost:${ZITADEL_PORT:-8081}` | The Zitadel instance to configure |
| `WEB_URL` | `http://localhost:3000` | Base of the redirect URIs |
| `EXTRA_WEB_URLS` | `http://localhost:3100` when `WEB_URL` is `http://localhost…`, else none | Further origins that may sign in, comma-separated; locally the port of the Playwright server, so sign-in can be tried there next to `pnpm dev` |
| `ZITADEL_SETUP_TOKEN` | read from the local container | A personal access token of a user with instance-owner rights (cloud) |
| `ROTATE_SECRET=1` | off | Issue a new client secret; the old one stops working |
| `ENV_FILE` | `apps/web/.env.local` | Where the values are written |

## Cloud setup (managed Zitadel)

**Status:** not set up. ADR 010 makes it conditional: confirm on zitadel.com that the chosen plan offers **EU data residency** and check the **current pricing** before signing up; if either fails, fall back to Keycloak and write a new ADR.

One-off steps in the Zitadel Cloud console:

1. Create the instance in an **EU region**. Note its domain (later a custom domain such as `auth.open-metrics.com`, with the DNS records Zitadel asks for).
2. **SMTP:** configure the production email provider (sender `noreply@` on our domain), so verification and reset emails come from Open Metrics.
3. **Email verification:** confirm that the hosted login requires email verification before sign-in completes (the local stack sets `EMAIL_VERIFICATION=true` on the self-hosted login UI). The backend refuses accounts without `email_verified` in any case (see [Backend](#backend)).
4. **Setup user:** create a service user, grant it **IAM Owner**, and create a personal access token with a short expiry. Treat the token as a secret.
5. Run the script against the instance, writing the values outside the repository:

   ```bash
   ZITADEL_URL=https://<instance-domain> \
   WEB_URL=https://<dashboard-domain> \
   ZITADEL_SETUP_TOKEN=<token> \
   ENV_FILE=$HOME/openmetrics-cloud-identity.env \
   node deploy/zitadel/setup.mjs
   ```

6. Copy `AUTH_ZITADEL_*` and `AUTH_SECRET` from that file into the deployment's secret store, and set the backend's `OPENMETRICS_IDENTITY_ISSUER` and `OPENMETRICS_IDENTITY_AUDIENCE` (the project ID) to match (the private `infrastructure` repository holds environment files **without** secrets; secrets live in the server's environment or the CI environment's secrets), then delete the file and revoke the setup token.
7. Upload the logo and icon in the console (Branding), and check the login pages.
8. Check the acceptance criteria: a test user can sign up, verify the email and sign in on the hosted page of the cloud instance.

## Invitations

When an owner or admin invites an address, the backend can create the Zitadel account for it, so the person gets an email from Zitadel to set up their sign-in (an invite code) next to the invitation email from Open Metrics. This needs a service user that may create users:

1. In the Zitadel console, open the organization new accounts belong to and note its **Resource ID**.
2. Create a service user (for example `openmetrics-invitations`), grant it **Org User Manager** in that organization, and create a personal access token for it. Treat the token as a secret.
3. Set the backend's `OPENMETRICS_IDENTITY_ADMIN_TOKEN` and `OPENMETRICS_IDENTITY_ADMIN_ORGANIZATION_ID` (in the Compose files from `ZITADEL_ADMIN_TOKEN` and `ZITADEL_ADMIN_ORGANIZATION_ID`). The API is the issuer's unless `OPENMETRICS_IDENTITY_ADMIN_URL` is set.
4. Optionally set `OPENMETRICS_IDENTITY_ADMIN_INVITE_URL_TEMPLATE` (`ZITADEL_INVITE_URL_TEMPLATE`), the link of Zitadel's invite email with `{{.UserID}}`, `{{.Code}}` and `{{.OrgID}}`; without it Zitadel links its own login page.

Without the token nothing is called: the invitation email tells the person to create an account with the invited address. Either way only a user whose **verified** email is the invited address can accept. If Zitadel cannot be reached, the invitation is refused with `503` and nothing is stored.

## Two-factor authentication and sessions

Account security (C5, #387) uses the same service user and token as invitations; **Org User Manager** may read users' sign-in methods and read and end their sessions.

- **Requiring two-factor authentication:** an owner can require it for an organization (Settings → General, `updateOrganization` with `require_mfa`). The backend asks Zitadel which sign-in methods a member has set up (`GET /v2/users/{id}/authentication_methods`); an authenticator app (TOTP), a security key (U2F), a passkey, or a one-time code by SMS or email counts. A member without one gets `403 mfa_required` from every operation of the organization and its sites, except reading the organization and leaving it, and the web app sends them to `/mfa-required`, which links to the account page. Zitadel asks for a second factor at sign-in once one is set up. The answer is kept for 5 minutes when a factor is set up and for 10 seconds when not, so a member who has just set one up gets in at once. Without the admin token the backend cannot ask: requiring it is refused (`409`), and an organization that already requires it lets members in (logged, not enforced), so removing the token never locks everyone out.
- **Sessions:** Settings → General lists the browsers the user is signed in with (Zitadel's session API, `POST /v2/sessions/search` by user) and signs out one or all others (`DELETE /v2/sessions/{id}`), marking this browser by the `sid` claim of its ID token. Ending a Zitadel session does not revoke the access and refresh tokens issued for it, and the backend validates JWT access tokens itself. So the web app's proxy asks Zitadel's userinfo endpoint once a minute whether the session is still active (userinfo refuses tokens of an ended session), and signs the browser out when it is refused. It asks with the current access token before refreshing it, because a token issued after the session ended passes. Without the admin token the sessions card says that sessions cannot be shown.
- Requiring two-factor authentication and ending sessions are audited (`organization.mfa_requirement_changed`, `session.ended`). Zitadel's own login policy can force MFA for a whole Zitadel organization as well; Open Metrics organizations are not Zitadel organizations, so this setting is per Open Metrics organization.

## Secrets

- Client secrets, `AUTH_SECRET` and setup tokens are **never committed**. `apps/web/.env.local` and every other `.env*` file except `.env.example` are git-ignored.
- The local values are development credentials for a local container; they are worthless outside it.
- Rotate the cloud client secret with `ROTATE_SECRET=1` and update the secret store; the previous secret stops working at once.

## Troubleshooting

| Problem | Fix |
| --- | --- |
| `Could not read the setup token from the local Zitadel` | The stack is not running (`pnpm stack:up`), or it was created before the setup user existed. Reset it with `docker compose -f deploy/docker-compose.yml down -v` (deletes the local databases) and start again |
| No verification or reset email | Look in Mailpit (http://localhost:8025); check `docker compose -f deploy/docker-compose.yml logs zitadel-api` for SMTP errors |
| Login pages still show old texts | The login UI caches texts; the script restarts the local `zitadel-login` container when it changes them. Elsewhere, restart the login UI |
| `redirect_uri` error on sign-in | The web app runs on another URL than `WEB_URL`; run the script with the right `WEB_URL` |
| `UntrustedHost` on sign-in with `next start` | Set `AUTH_URL` to the public URL, or `AUTH_TRUST_HOST=true` behind a proxy that sets `Host` |
| Sign-in page says the session expired | The refresh token was refused (expired, revoked, or used by another instance); sign in again |
| `invalid_client` | The secret in `apps/web/.env.local` is outdated; run `ROTATE_SECRET=1 pnpm identity:setup` |
