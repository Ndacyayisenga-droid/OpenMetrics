# Phase 3 validation, round 1: developer tests of schemas, Explorer and Playground

- **Status:** Prepared; **not yet conducted**. No findings are recorded below yet.
- **Issue:** [#108](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/108)
- **Reference:** [ARCHITECTURE.md](../ARCHITECTURE.md), section 14.1 (Phase 3: developer experience) and the Phase 3 definition in section 13
- **Material:** the session guide below; the [notes template](interview-notes-template.md); the rules in [README.md](README.md)
- **Needs:** at least 5 developers who instrument analytics in their own work and have not built Open Metrics, a site on production or staging they can send events to, and a facilitator.

## A change to the plan: the sessions move after the build

Section 14.1 asks for prototype tests **before** the full Phase 3 UI is built. The owner decided on 2026-12-25 to build Phase 3 first and hold the developer sessions later, because nobody is available to run them now. This round therefore tests the real pages (Event Schemas, Event Explorer with its Rejected tab, Playground, API keys) as they are built in #119–#122, not throwaway prototypes. Until then, the Explorer page with sample data can be shown.

What this costs: findings arrive after the UI is built, so a finding that changes the design costs a rework instead of a prototype change. To keep that cost low, hold this round as soon as the Explorer, Schemas and Playground pages are on staging, before the SDKs and CLI (#124–#126) are published, and before the second round (#128).

## Questions to answer

| # | Question | Decision it informs |
| --- | --- | --- |
| Q1 | Can a developer define an event schema (name, typed properties, required properties, enums) without help, and does the "create schema from observed properties" path match how they would start? | Schemas UI and API (#111, #120) |
| Q2 | When an event is rejected or warned, does the developer find out why within seconds, in the Explorer, the tracker console or the API response, and know how to fix it? | Diagnostics, Explorer, tracker debug mode (#113, #118, #119, #123) |
| Q3 | Do they understand the validation modes off, warn and enforce per environment, and which one they would choose for staging and for production? | Validation defaults (#110, #112) |
| Q4 | Is the Playground the place they would test an event, or would they rather use the CLI or their own code? | Playground and CLI scope (#122, #126) |

## Session guide (45–60 minutes, screen shared, thinking aloud)

Give the developer a site with a tracking key and, once #115 is done, a secret key. Do not explain the product beyond the opening sentence: "Open Metrics is privacy-first analytics with event validation for developers."

1. **Warm-up (5 min).** Which analytics tools do you instrument today? What went wrong the last time an event was wrong or missing, and how did you find out?
2. **Define an event (10 min).** "Your shop sends a `signup` event with a `plan` property that must be `free`, `pro` or `team`. Make Open Metrics check it." Note where they go first (Schemas, docs, Explorer), whether they find "create schema from observed properties", and the time to a saved schema.
3. **Break it (10 min).** "Send a `signup` with `plan: enterprise`." With the mode on warn, then on enforce. Note where they look for the result, how long until they see the reason code, and whether they can say what to change.
4. **Find a problem (10 min).** Show a site with a few rejected and warned events. "Something is wrong with the checkout events. Find out what." Note whether they find the Rejected tab and the data-quality view, and whether the enrichment details (browser, country, environment) help.
5. **Test before shipping (10 min).** "You are adding a new event. Check it works before you deploy." Note whether they use the Playground, the CLI or their own code, and whether the test event reaches the real pipeline.
6. **Wrap-up (5 min).** What would stop you from using this? What is missing compared with your current tool? May we contact you for the second round (#128)?

**Measured per session:** completion of tasks 2–5 (alone, with help, not done); time to a saved schema; time from sending an invalid event to seeing its reason code; every problem with where it happened and how long it cost.

| Code | Developer (anonymised) | Stack | Task 2 | Task 3 (time to reason code) | Task 4 | Task 5 (tool used) | Date |
| --- | --- | --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — | — | — |

## Pass marks

- At least 4 of 5 developers complete tasks 2 and 3 without help.
- Every developer sees the reason code for an invalid event within 10 seconds of sending it, in at least one of the three places (Explorer, tracker console, API response).
- Every problem that cost more than a minute gets a follow-up issue or a change to a Phase 3 issue before it is closed.

## Participants

Anonymised; no names, emails, company names or site addresses (see [README.md](README.md)).

| Code | Role (anonymised) | Date |
| --- | --- | --- |
| — | Not yet conducted | — |

## Findings

To be written after the sessions, per question Q1–Q4. Say how many developers each finding comes from, separate what they did from what they said, and include contradicting evidence.

## Decisions

| Finding | Decision informed | Outcome | Recorded in (issue, ADR, section) |
| --- | --- | --- | --- |
| — | Phase 3 scope and UX | Pending sessions | — |

## Limitations

To be filled in: number of developers, how they were recruited, their stacks, and that the sessions tested built pages rather than prototypes (see above).
