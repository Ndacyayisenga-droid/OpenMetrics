# 018. Trunk-based development, Conventional Commits, release-please and a per-phase definition of done

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 13.3, 19.3 and 19.4; [CONTRIBUTING.md](../../CONTRIBUTING.md); issues #3 and #29

## Context

The product is built by one developer, increasingly with AI coding assistants, and is meant to accept outside contributors later. Without a fixed workflow, long-lived branches drift, history becomes hard to read, releases and changelogs are written by hand, and "done" means different things for different changes. Decisions made in conversations are lost unless they are written down.

## Decision

- **Trunk-based development:** short-lived branches from `main` (`<type>/<short-description>`), merged through pull requests, even when working alone. CI must be green before merge.
- **Small vertical slices:** each pull request addresses one issue, works end to end and links it with `Closes #N`.
- **Conventional Commits:** commit messages and pull request titles use `<type>(<scope>): <summary>` with the types and scopes in CONTRIBUTING.md; breaking changes are marked with `!` and a `BREAKING CHANGE:` footer.
- **Squash merge and linear history:** the pull request title becomes the commit on `main`. The target ruleset on `main` requires a pull request, the required status checks, linear history and squash merges, and forbids force pushes (issue #3).
- **release-please** derives versions and changelogs from the Conventional Commits on `main`; images are tagged with the version and the commit SHA (#73); SBOMs and signatures from Phase 5. It is set up before the first tagged release that is deployed to production (#75).
- **Definition of done:** every phase meets the common criteria in section 13.3; the pull request template turns them into a checklist, and items that do not apply are struck through with a reason.
- **Decisions are recorded as ADRs** in `docs/adr/` in the same pull request that introduces or reverses them.
- **Planning:** GitHub Issues with `type:*`, `area:*` and `phase:*` labels and one milestone per phase; issues are worked on in order of their code (`[P0-04]`).
- Generated code, including code written with AI assistants, goes through the same tests, review checklist and security checks as hand-written code.

## Consequences

- `main` stays releasable; history on `main` is one readable commit per change, which release-please can turn into a changelog.
- Contributors find the rules in one place (CONTRIBUTING.md and the pull request template), and reviews check against them.
- Until the ruleset exists, the rules depend on discipline: GitHub does not offer rulesets or branch protection for this private repository on the current plan (issue #3 stays open). The repository also still allows merge commits and rebase merges; switching the merge settings to squash only enforces part of the rule without a ruleset.
- Conventional Commits are not yet checked automatically; a pull-request-title check can be added with release-please.
- Changing any of these rules is done by a new ADR and an update to CONTRIBUTING.md.
