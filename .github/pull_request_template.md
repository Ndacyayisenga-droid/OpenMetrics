## Summary

<!-- What does this change do, and why? Keep the PR focused on one issue. -->

Closes #

## How to test

<!-- Steps a reviewer can follow to see the change working. -->

## Checklist

Based on the phase definition of done (docs/ARCHITECTURE.md, section 13.3). Tick what applies, and strike through or explain anything that does not apply.

**General**
- [ ] The PR title is a Conventional Commit (`feat(web): ...`, `fix(ingest): ...`)
- [ ] Automated tests cover the change and CI is green
- [ ] User and API documentation are updated

**Contracts and data**
- [ ] `contracts/` (OpenAPI, tracking protocol), generated clients and fixtures are updated; no undocumented endpoints
- [ ] Database migrations run forward cleanly and the previous release keeps working with the new schema (expand → migrate → contract)
- [ ] New data stores or derived tables are included in retention, deletion and backups (section 9)
- [ ] New or changed metrics have a glossary definition and a golden-dataset test

**Security and privacy**
- [ ] Every new endpoint is authorized and validates its input
- [ ] Tenant-isolation tests are extended; tracking keys cannot read data (section 10)
- [ ] No IP addresses, secrets or personal data in logs, stored data or error reports

**Accessibility and UI**
- [ ] Keyboard navigation works on new or changed pages
- [ ] Interactive elements and charts have screen-reader labels
- [ ] axe reports no serious violations
- [ ] All user-facing strings are in the message catalogue (`messages.ts`)

**Operations**
- [ ] Monitoring covers new paths (errors reported, health checks, key metrics)
