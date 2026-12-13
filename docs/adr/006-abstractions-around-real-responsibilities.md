# 006. Abstractions only around real responsibilities

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 13), 1.1 (principle 4) and 12; issue #27

## Context

Earlier drafts defined interfaces for technologies that might arrive later: a salt store, a rate limiter, a query cache and a real-time feed, each meant to be swapped for Valkey or Redpanda one day. Interfaces designed before the second implementation exists usually encode the first implementation's assumptions, cost effort to maintain and still need rework when the real technology arrives. For one developer, that effort competes directly with product work.

Some boundaries are different: they separate real responsibilities that exist now or have a known second implementation.

## Decision

We introduce an abstraction only around a **real responsibility**:

- **Module boundaries** in the modular monolith ([ADR 003](003-spring-boot-modular-monolith.md)), enforced by Spring Modulith tests.
- **Event storage**: `EventWriter` ([ADR 005](005-eventwriter-boundary.md)).
- **Job execution**, when background jobs beyond simple scheduled tasks arrive (Phase 4).
- **Identity-provider administration**: `IdentityProviderAdmin` in the `identity` module, because inviting users and configuring SSO are provider-specific (section 5.6).

We do **not** build interfaces for hypothetical infrastructure: salt store, rate limiter, query cache, real-time feed or similar. They are plain classes using in-process state or PostgreSQL. When a trigger in section 12 is reached (for example a second instance that must share rate limits through Valkey), the affected classes are **refactored** and the decision is recorded in an ADR.

## Consequences

- Less code and fewer indirections now; tests exercise real behaviour instead of mocks of speculative interfaces.
- Adding shared infrastructure later is a refactoring of a few classes, not a drop-in replacement; the cost is paid when the need is proven.
- Reviewers can reject an interface that has one implementation and no named responsibility from this list.
- New boundaries can be added by a new ADR when a responsibility becomes real.
