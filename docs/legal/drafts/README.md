# Drafts for counsel

Drafts of the documents counsel reviews before the commercial launch (#401). None of them is in force, and there is no
website to publish them on yet ([issues.md](../../../issues.md), entry 101).

| Draft | Published at, once approved | Role of Open Metrics |
| --- | --- | --- |
| [terms-of-service.md](terms-of-service.md) | Website `/terms`; accepted in the dashboard ([../README.md](../README.md)) | Provider |
| [privacy-policy.md](privacy-policy.md) | Website `/privacy` | Controller for its own users and website visitors |
| [dpa.md](dpa.md) | Website `/dpa`, part of the terms | Processor for customers' visitor data |
| [cookie-free-statement.md](cookie-free-statement.md) | Documentation, for customers' own privacy policies | — |
| Sub-processor list | Website `/subprocessors`, Annex 3 of the DPA | — |
| Processing description | [../privacy-assessment.md](../privacy-assessment.md) | — |

## What counsel is asked

1. Review each draft against the governing law the owner chooses, and fill in or replace the bracketed choices.
2. Check that the drafts match what the software does, as described in [../privacy-assessment.md](../privacy-assessment.md)
   and the public documentation (https://docs.open-metrics.com/privacy/ and /data/guarantees/), and that nothing claims the data is anonymous,
   that the service is "GDPR compliant" or that consent is never needed (docs/ARCHITECTURE.md, section 15.4).
3. Answer the open questions of the privacy assessment (section 7), which the drafts depend on.

## After approval

Record the approval in [../README.md](../README.md) ("Approvals"), publish the texts on the website's
`/terms`, `/privacy`, `/dpa` and `/subprocessors` pages, keep the sub-processor list and the privacy assessment's
section 6 in step, and set
`TERMS_VERSION`.
