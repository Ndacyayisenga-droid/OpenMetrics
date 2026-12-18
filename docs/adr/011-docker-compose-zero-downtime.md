# 011. Docker Compose with zero-downtime deploys; Kubernetes only when triggered

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 5.2, 7.3, 12, 17 and 19.4; decision 7 approved in issue #1; issue #28
- **Amended:** 2026-12-15, staging on Coolify (see [Amendment](#amendment-2026-12-15-staging-on-coolify))

## Context

Phase 1 runs a reverse proxy, `web`, `backend`, PostgreSQL and ClickHouse, operated by one developer. The tracking endpoint must stay available during releases: with direct inserts ([ADR 005](005-eventwriter-boundary.md)), a restart rejects tracking events with `503`, and browsers do not retry, so every deploy without care loses data.

Options considered:

1. **Kubernetes** from the start: rolling deploys and autoscaling, but a cluster to run and learn for a handful of containers.
2. **Coolify** on our own VMs: Git-based deploys and TLS, but another platform in the path.
3. **Plain Docker Compose** with a deploy script run from CI.

Decision 7 in section 21.1 chose Hetzner as the hosting provider and no Coolify.

## Decision

- Production runs on **Hetzner** VMs in Germany with **plain Docker Compose** (`deploy/docker-compose.prod.yml`); backups go to Hetzner Object Storage in a second location. **No Coolify.**
- Deploys are **zero-downtime from Phase 1**: a script run from CI on a tagged release starts the new `web` and `backend` containers next to the old ones, waits until their health checks report ready, switches the reverse proxy to them, drains and stops the old containers. A failed health check leaves the old version serving.
- The same images run locally (`deploy/docker-compose.yml`), in CI and in production; configuration comes from environment variables (12-factor), and every image has health probes.
- Database migrations follow **expand → migrate → contract** ([ADR 004](004-clickhouse-and-postgresql.md)), so the old and new versions can run side by side during the switch.
- **Kubernetes** (and Helm, Argo CD) is introduced only when a trigger in section 12 is reached: high availability that VMs and managed services cannot provide simply, autoscaling, or enterprise demand for Helm. Before that, Phase 6 first considers managed databases and two VMs behind a load balancer.

## Consequences

- Few moving parts: Compose, a reverse proxy and a deploy script the developer fully understands.
- Ingestion stays available during releases; the deploy script and the health checks are tested in staging before production.
- A single VM is a single point of failure until Phase 6; RPO and RTO follow from the backup schedule (section 9.4) and are stated honestly.
- Rollback is "deploy the previous tag"; migrations must therefore never break the previous release.
- Moving to Kubernetes later is a packaging change, because the containers already follow 12-factor rules and expose health probes.

## Amendment (2026-12-15): staging on Coolify

Staging runs on an existing VM managed by **Coolify**, which deploys [`deploy/docker-compose.staging.yml`](../../deploy/docker-compose.staging.yml) from Git and terminates TLS ([docs/staging.md](../staging.md)). It was available at once and gives every service a public HTTPS URL without a deploy script. Until December 2026 its VM could not run ClickHouse (its virtual CPU lacked SSE4.2), so staging used ClickHouse Cloud until the provider changed the CPU type.

The production decision is unchanged: plain Docker Compose on Hetzner with the zero-downtime deploy script, and no Coolify. Staging therefore does not yet exercise that script; it is tested on a production-like VM when it is written (issue #75).
