# Product validation

Records of the validation activities in [docs/ARCHITECTURE.md](../ARCHITECTURE.md), section 14: what was checked with real users, what we learned and which decisions it changed. One file per phase (`phase-0.md`, `phase-1.md`, …), plus the material used to run the activities.

| Phase | Activity | Files | Status |
| --- | --- | --- | --- |
| 0 | 5–10 interviews with website owners, marketers and developers | [phase-0.md](phase-0.md), [phase-0-interview-guide.md](phase-0-interview-guide.md), [interview-notes-template.md](interview-notes-template.md) | Prepared; interviews not yet conducted |
| 1 | Observed installs by 3–5 developers, side-by-side comparison on volunteer sites, early-access sites and activation measures | [phase-1.md](phase-1.md), [phase-1-install-guide.md](phase-1-install-guide.md), [activation-measures.sql](../../db/runbooks/activation-measures.sql) | Prepared; not yet conducted |
| 2 | Usefulness of reports: which reports and filters are used (usage counters), interviews with 5–8 early-access site owners | [phase-2.md](phase-2.md), [interview-notes-template.md](interview-notes-template.md) | Prepared; usage counters running; interviews not yet conducted |
| 3 (round 1) | Developer tests of schemas, Explorer and Playground with at least 5 developers; held on the built pages, after the build (see the file) | [phase-3-round-1.md](phase-3-round-1.md), [interview-notes-template.md](interview-notes-template.md) | Prepared; not yet conducted |
| 5 | Pricing interviews with 8–12 early-access users and prospects; conversion from early access to paid, per cohort | [phase-5.md](phase-5.md), [interview-notes-template.md](interview-notes-template.md), [conversion-measures.sql](../../db/runbooks/conversion-measures.sql) | Prepared; not yet conducted (needs prices from #382) |

## Rules for interview records

This repository is public. Interview records follow the same privacy rules as the product:

- **No personal data in the repository.** Participants are referred to by a code (`P01`, `P02`, …) and a role description ("marketer at a 20-person agency"). Names, emails, company names, recordings and raw transcripts stay out of Git.
- Raw notes and recordings, if any, are kept in a private location with access limited to the interviewer, and deleted when the phase summary is written, at the latest after 6 months. Recording only with explicit consent, asked at the start.
- Quotes are short, paraphrased where they could identify someone, and attributed only by code.
- Participants can ask for their notes to be removed at any time; the summary is then updated.

## How a finding becomes a decision

Each phase file ends with a **decisions** table: the finding, the decision it informs (scope, labels, priority), what changed and where (issue, ADR, ARCHITECTURE.md section). A finding that changes an accepted decision needs a new ADR ([docs/adr](../adr/README.md)).
