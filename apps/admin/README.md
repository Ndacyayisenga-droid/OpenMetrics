# apps/admin

The internal admin console for Open Metrics staff (docs/ARCHITECTURE.md feature C9): find an organization by ID,
member email, hostname or name; read its account metadata; give and revoke plan and limit overrides; flag and resolve
abuse; suspend and lift event collection; cancel a member's account deletion during its grace period; read a site's analytics while the customer has granted support access; read
the admin audit. It calls the Admin API (`contracts/admin-openapi.yaml`) with the staff member's own
access token, which decides what each staff role may do and records every call.

It runs on a private host, never under the customer app's domain. Setup and configuration: [docs/admin.md](../../docs/admin.md).

```sh
pnpm --filter @openmetrics/admin dev        # port 3100, fixture mode: no sign-in, no backend
pnpm --filter @openmetrics/admin test
pnpm --filter @openmetrics/admin build
```

- `src/auth.ts`, `src/lib/tokens.ts`, `src/lib/session.ts`: sign-in with the staff OIDC client; the access token stays
  in the encrypted session cookie and is read on the server only.
- `src/lib/api.ts`: the Admin API client; `src/lib/fixtures.ts` answers in fixture mode.
- `src/lib/actions.ts`: the server actions behind the forms.
- `src/app`: search (`/`), an organization (`/organizations/[id]`), a site's analytics with consent
  (`/organizations/[id]/sites/[siteId]`; every load is in the customer's audit log), the audit (`/audit`), sign-in
  (`/login`).
