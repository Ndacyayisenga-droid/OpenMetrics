# Drafts for counsel

Drafts of the documents counsel reviews before the commercial launch (#401). None of them is in force. The website's
legal pages say what each document will cover until the approved text replaces them.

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
   and the public documentation (`/docs/privacy`, `/docs/guarantees`), and that nothing claims the data is anonymous,
   that the service is "GDPR compliant" or that consent is never needed (docs/ARCHITECTURE.md, section 15.4).
3. Answer the open questions of the privacy assessment (section 7), which the drafts depend on.

## After approval

Record the approval in [../README.md](../README.md) ("Approvals"), put the texts on the website pages
(`apps/website/src/app/{terms,privacy,dpa,subprocessors}`) in place of the placeholders, update
`apps/website/src/app/subprocessors/page.tsx` and the privacy assessment's section 6 together, and set
`TERMS_VERSION`.
