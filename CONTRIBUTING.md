# Contributing to Open Metrics

Thank you for your interest in contributing. This guide explains how work is planned, how to make a change and what a pull request needs before it can be merged.

## Before you start

- Read [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md). It describes the product, the architecture and the phased roadmap.
- Pick an open issue, or open one first for anything larger than a small fix. Issues are worked on in order: the code in the title (for example `[P0-04]`) shows the phase and position, and each issue lists what it depends on.
- Comment on the issue to say you are working on it.
- **Security vulnerabilities must not be reported in public issues.** See [`SECURITY.md`](SECURITY.md).

## Local setup

See the [README](README.md) for prerequisites and commands.

## Workflow

We use **trunk-based development**: short-lived branches from `main`, merged through pull requests.

### 1. Create a branch

Branch from an up-to-date `main`:

```bash
git checkout main
git pull --rebase origin main
git checkout -b <type>/<short-description>
```

Use the same types as for commits, for example:

- `feat/tracking-endpoint`
- `fix/timezone-day-boundary`
- `docs/metric-glossary`
- `chore/ci-cache`

### 2. Commit with Conventional Commits

Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/):

```
<type>(<optional scope>): <short summary in the imperative>

<optional body explaining what and why>

<optional footer, e.g. Closes #12>
```

| Type | Use for |
| --- | --- |
| `feat` | A new feature |
| `fix` | A bug fix |
| `docs` | Documentation only |
| `test` | Adding or fixing tests |
| `refactor` | Code change that neither fixes a bug nor adds a feature |
| `perf` | Performance improvement |
| `build` | Build system or dependencies |
| `ci` | CI configuration |
| `chore` | Other maintenance |

Common scopes: `web`, `backend`, `ingest`, `tracker`, `contracts`, `deploy`, `db`.

Examples:

```
feat(ingest): reject events with nested properties deeper than 3 levels
fix(web): keep the selected range when switching sites
docs: add the Phase 1 metric glossary
```

Mark breaking changes with `!` after the type (`feat(contracts)!: ...`) and a `BREAKING CHANGE:` footer. Versions and changelogs are generated from these messages.

### 3. Keep your branch up to date

Rebase on `main` instead of merging `main` into your branch:

```bash
git fetch origin
git rebase origin/main
```

### 4. Open a pull request

- Keep pull requests small and focused on one issue. A vertical slice that works end to end is better than a large change.
- Fill in the pull request template, including the checklist.
- Link the issue with `Closes #<number>`.
- CI must be green before merging.
- Pull requests are **squash-merged**, so the pull request title becomes the commit message on `main`. Write the title as a Conventional Commit.

A ruleset on `main` enforces this, with no bypass:

- Changes reach `main` only through a pull request. Direct pushes, force pushes and deleting the branch are refused.
- The history stays linear: squash merge is the only merge method. The commit message is the pull request title, with no body.
- Every CI job and both CodeQL analyses must pass. A job that the change does not need is skipped, and a skipped job counts as passed. If you rename a job in `.github/workflows/ci.yml` or `codeql.yml`, rename it in the ruleset too (Settings → Rules → Rulesets → `main`). Otherwise every pull request waits for a check that never comes.
- A pull request opened by a workflow with `GITHUB_TOKEN`, such as the release PR or the GeoIP update, does not start CI. Close and reopen it to run the checks.

Secret scanning with push protection is on. A push that contains a recognised secret is refused before it reaches GitHub.

## Definition of done

A change is done when it meets the checks in the pull request template. They come from the phase definition of done in [`docs/ARCHITECTURE.md`, section 13.3](docs/ARCHITECTURE.md#133-definition-of-done-for-every-phase). In short:

- Tests cover the change, and CI is green.
- Contracts (`contracts/`), generated clients and fixtures are updated, and there are no undocumented endpoints.
- New endpoints are authorized, validate their input and are covered by the tenant-isolation tests.
- New data stores are part of retention, deletion and backups.
- New or changed metrics have a glossary definition and a golden-dataset test.
- UI changes are keyboard accessible, labelled for screen readers and pass axe checks.
- All user-facing strings are in the message catalogue (`messages.ts`), with a German version in `messages.de.ts`.
- User and API documentation are updated.

## Architecture decisions

Significant technical decisions are recorded as Architecture Decision Records in `docs/adr/`. If your change introduces or reverses such a decision, add or update an ADR in the same pull request.

## Code of conduct

Everyone taking part in this project is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Licence

Open Metrics is licensed under the [Eclipse Public License 2.0](LICENSE). By contributing, you agree that your contributions are licensed under the same terms.
