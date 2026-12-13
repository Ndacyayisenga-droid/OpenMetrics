# 010. Identity provider: managed Zitadel with standard OIDC

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 5.6, 15.1 and 18; decision 4 approved in issue #1; [deploy/README.md](../../deploy/README.md); issue #28

## Context

The product needs sign-in with MFA (TOTP, passkeys), social login, email verification and password reset from Phase 1; enterprise SSO (SAML, OIDC) per customer organization and SCIM in Phase 7; EU data residency for the cloud; and a self-hostable option for the self-hosted edition.

Running an identity platform (upgrades, backups, theming, security patches) is real operating work for one developer. Options compared in section 5.6:

1. **Keycloak**, self-run: mature, Apache-2.0, highest operating effort.
2. **Zitadel**, managed by the vendor or self-run: organizations as a core concept, low effort when managed, AGPL-3.0 when self-run.
3. A managed proprietary provider (Auth0, Entra External ID, Cognito): lowest effort, but no self-hosted option and higher lock-in.

## Decision

- The cloud service uses **managed Zitadel**, on condition that **EU data residency on the chosen plan and current pricing are confirmed on zitadel.com before sign-up**. If either fails, **Keycloak** (self-run or from an EU managed-Keycloak provider) is the fallback. SCIM maturity is re-checked before Phase 7.
- The application depends only on **standard OIDC**:
  - `apps/web` signs in with Auth.js ([ADR 002](002-nextjs-bff.md));
  - the backend is a Spring Security **resource server** that validates issuer and audience.
- PostgreSQL `users` holds the **application profile**, keyed by `idp_issuer` + `idp_subject` (unique together), with cached `email` and `display_name`. There are **no passwords** and no second authentication system.
- **Authorization stays in the application**: memberships and roles live in PostgreSQL, not in identity-provider roles.
- Provider-specific administration (inviting users, configuring an enterprise SSO connection) goes through one `IdentityProviderAdmin` interface in the `identity` module ([ADR 006](006-abstractions-around-real-responsibilities.md)).
- Local development and integration tests run Zitadel in a container (`deploy/docker-compose.yml`). Self-hosted installs use a bundled self-hostable provider or the customer's own OIDC provider (section 18).

## Consequences

- No identity platform to run in the cloud for Phase 1; MFA, social login and later enterprise SSO come from the provider.
- Changing provider means a new OIDC configuration, a new `IdentityProviderAdmin` implementation and a migration of `idp_issuer`/`idp_subject` mappings, not a rewrite; permissions move with the database.
- The managed plan is a sub-processor with its own pricing and availability; both are reviewed before sign-up and before the commercial launch.
- Shipping Zitadel unmodified as a separate service in the self-hosted edition is believed to be compatible with AGPL-3.0; this is to be confirmed before Phase 7.
- Two OIDC clients are needed from Phase 5 (dashboard and staff admin console with MFA), configured in the same provider.
