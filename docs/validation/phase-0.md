# Phase 0 validation: user interviews

- **Status:** Prepared; **interviews not yet conducted**. No findings are recorded below yet.
- **Issue:** #30
- **Reference:** [ARCHITECTURE.md](../ARCHITECTURE.md), section 14.1
- **Material:** [interview guide](phase-0-interview-guide.md), [notes template](interview-notes-template.md), rules in [README.md](README.md)

## Questions to answer

| # | Question | Decision it informs |
| --- | --- | --- |
| Q1 | Which reports and capabilities do people need before they would install Open Metrics on a real site? | Phase 1 scope (section 13, Phase 1) |
| Q2 | Are "Visitors" (sum of daily unique visitors) and "Average daily visitors" understood as defined? | Metric labels (section 4.3, [docs/metrics.md](../metrics.md)) |
| Q3 | Do sessions, goals and funnels (Phase 2) matter more than schemas, validation, environments and the Explorer (Phase 3), and for whom? | Order of Phase 2 and Phase 3 (section 13.2) |
| Q4 | How much do cookies and consent, EU hosting and self-hosting matter in practice? | Positioning; Phase 7 priority |
| Q5 | How do developers find broken or missing events today, and what does it cost them? | Phase 3 scope; the developer-analytics differentiator (section 2.2) |

## Recruiting plan

Target: **5–10 interviews**, at least one per segment, ideally:

| Segment (section 2.1) | Target | Where to find them | Conducted |
| --- | --- | --- | --- |
| Website owners (small businesses, creators) | 2–3 | Personal network, local business groups | 0 |
| Marketers (incl. agencies with several client sites) | 2–3 | Agency contacts, marketing communities | 0 |
| Developers (SaaS and product teams) | 2–3 | Open-source and Java/JavaScript communities, meetups | 0 |
| Privacy-sensitive organization (public sector, education, healthcare) | 1 | Open-source and public-sector contacts | 0 |

Exclude people who have seen the architecture document or the prototype in detail; they know the intended answers.

## Participants

Anonymised; no names, emails or company names (see [README.md](README.md)).

| Code | Segment | Role (anonymised) | Current tools | Date |
| --- | --- | --- | --- | --- |
| — | — | No interviews yet | — | — |

## Findings

To be written after the interviews. For each question Q1–Q5: what we heard (with the number of participants who said it, e.g. "4 of 7"), representative paraphrased quotes by code, and contradicting evidence. Separate what people **did** (strong evidence) from what they **said they would do** (weak evidence).

### Q1 Phase 1 scope

_Not yet conducted._

### Q2 Metric labels

_Not yet conducted._ Record how many participants interpreted each card as defined, their answer to the "three days" question and the words they used.

### Q3 Phase 2 vs Phase 3 priority

_Not yet conducted._ Record the priority exercise results per segment:

| Capability | Website owners | Marketers | Developers | Privacy-sensitive | Total |
| --- | --- | --- | --- | --- | --- |
| Visits, bounce rate, visit duration | | | | | |
| Goals and conversion rates | | | | | |
| Funnels | | | | | |
| Event schemas with validation | | | | | |
| Environments | | | | | |
| Live event explorer | | | | | |

### Q4 Privacy, hosting and consent

_Not yet conducted._

### Q5 Developer event quality

_Not yet conducted._

## Decisions

To be filled in from the findings. A change to an accepted decision needs a new ADR.

| Finding | Decision informed | Outcome | Recorded in |
| --- | --- | --- | --- |
| — | Phase 1 scope | Pending interviews | — |
| — | Metric labels | Pending interviews | — |
| — | Phase 2 vs Phase 3 priority | Pending interviews | — |

## Limitations

To be filled in: sample size and composition, how participants were recruited, and any bias this introduces (for example, recruiting only from the open-source community).
