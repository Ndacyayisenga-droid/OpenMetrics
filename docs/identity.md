# Identity provider setup

Open Metrics signs users in through **Zitadel** with standard OIDC ([ADR 010](adr/010-identity-provider.md), [ARCHITECTURE.md](ARCHITECTURE.md) section 5.6). Zitadel owns passwords, passkeys, MFA, email verification and password reset. Open Metrics keeps the user's profile, memberships and roles in PostgreSQL (`users`, `memberships`).

| Environment | Zitadel | Set up by |
| --- | --- | --- |
| Local development and CI | Container in `deploy/docker-compose.yml`, at http://localhost:8081 | `pnpm identity:setup` (also run by `pnpm dev:all` and by the CI stack job) |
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

The web app starts using them when sign-in is implemented. `pnpm dev:all` passes `AUTH_ZITADEL_PROJECT_ID` to the backend as `OPENMETRICS_IDENTITY_AUDIENCE`.

## Backend

The backend is an OIDC resource server for `/api/**` (`identity/IdentitySecurityConfiguration`). It accepts a request only with a JWT access token that is signed by a key from the provider's JWKS, has the configured issuer and contains the configured audience in `aud`, and has not expired. ID tokens are refused as well: Zitadel signs them with the same key and puts the project ID in their `aud` too, so the backend recognizes them by the claims only ID tokens carry (`azp`, `at_hash`, `c_hash`, `nonce`). Anything else, including a public tracking key sent as a bearer token, gets `401 unauthenticated` as problem details with `WWW-Authenticate: Bearer`. The signing keys are fetched on the first request, so the backend starts while Zitadel is still unreachable.

| Property (environment variable) | Default | Meaning |
| --- | --- | --- |
| `openmetrics.identity.issuer` (`OPENMETRICS_IDENTITY_ISSUER`) | `http://localhost:8081` | Expected `iss`; the keys are discovered from its OpenID configuration |
| `openmetrics.identity.audience` (`OPENMETRICS_IDENTITY_AUDIENCE`) | empty | Expected `aud`: the project ID. While it is empty, every token is refused and a warning is logged |
| `openmetrics.identity.jwk-set-uri` | discovered | Skips discovery, for example in tests |
| `openmetrics.identity.userinfo-uri` | `<issuer>/oidc/v1/userinfo` | Where email, name and locale come from (Zitadel access tokens do not carry them) |
| `openmetrics.identity.account-management-url` | `<issuer>/ui/console/users/me` | Returned as `account_management_url` by `GET /api/v1/me` |
| `openmetrics.identity.profile-refresh-interval` | `1h` | How long a stored profile is used before email and name are refreshed from userinfo |

The user is identified by the token's `iss` and `sub` (`users.idp_issuer`, `users.idp_subject`). On the first request the backend calls userinfo with the token and creates the profile; the locale is taken from the provider only then, because users choose the dashboard language in Open Metrics later. If userinfo fails when a stored profile exists, the stored profile is used; without one, the request gets `503 service_unavailable`.

**Email verification is enforced by the backend too:** if userinfo does not report `email_verified: true`, the request gets `403 forbidden`. The hosted login already requires verification; the backend check covers a login configuration that does not.

## Local setup

```bash
pnpm stack:up          # or pnpm dev:all, which also runs the next step
pnpm identity:setup
```

The script reads the token of the machine user `openmetrics-setup`, which Zitadel creates on its first start (`deploy/docker-compose.yml`, written to the `zitadel-bootstrap` volume). Emails go to Mailpit at http://localhost:8025.

### Try it

1. Open the authorize URL of the `web` client, or once sign-in exists in the web app, click Sign in. For a quick manual check:
   `http://localhost:8081/oauth/v2/authorize?client_id=<AUTH_ZITADEL_ID>&response_type=code&scope=openid%20email%20profile&redirect_uri=http://localhost:3000/api/auth/callback/zitadel&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256`
2. Click **Register new user**, enter a name and an email address, choose **Password** (or **Passkey**) and set it.
3. Open Mailpit, copy the code from the "Verify email" message, and enter it.
4. The browser is redirected to `http://localhost:3000/api/auth/callback/zitadel?code=...`: sign-up, verification and login worked. (Until the web app implements the callback, that page does not load; the `code` in the address bar is what matters.)
5. Sign in again with the same email and password; **Reset Password** on the password page sends a reset email to Mailpit.

This flow was tested end to end, including exchanging the code for tokens with the client secret and the PKCE verifier: the ID token has `email_verified: true`, and the access token is a JWT whose `aud` contains the project ID.

The Zitadel console is at http://localhost:8081/ui/console (`admin@openmetrics.localhost` / `Password1!`), for example to look at users or the `web` application.

### Options

| Variable | Default | Effect |
| --- | --- | --- |
| `ZITADEL_URL` | `http://localhost:${ZITADEL_PORT:-8081}` | The Zitadel instance to configure |
| `WEB_URL` | `http://localhost:3000` | Base of the redirect URIs |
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
| `invalid_client` | The secret in `apps/web/.env.local` is outdated; run `ROTATE_SECRET=1 pnpm identity:setup` |
