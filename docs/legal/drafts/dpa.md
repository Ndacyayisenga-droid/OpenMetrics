# Data processing agreement (draft for counsel)

> **Draft, not in force.** Prepared for review by counsel (#401) as an agreement under Article 28 GDPR between the
> customer (controller) and Open Metrics (processor). It forms part of the terms of service and is accepted with them.
> Text in [square brackets] is a placeholder. Annexes 1 to 3 describe the software as it is; keep them in step with
> [../privacy-assessment.md](../privacy-assessment.md) and the sub-processor list.

**Version:** [date of publication]

## 1. Subject and duration

1.1 The processor processes personal data on behalf of the controller to provide Open Metrics as described in the
terms of service and Annex 1, for as long as the controller uses the service and until the data is deleted under
section 9.

## 2. Instructions

2.1 The processor processes the data only on documented instructions of the controller. The terms, this agreement,
the controller's settings in the dashboard (for example retention, location precision, Do-Not-Track) and requests
made through the dashboard or the API are the controller's instructions.

2.2 The processor tells the controller without delay if it believes an instruction breaks the law.

## 3. Confidentiality

People authorised to process the data are bound to confidentiality. Staff see a customer's analytics only while an
owner of the customer has granted support access, read-only, for at most seven days; every view is recorded in the
customer's audit log.

## 4. Security

The processor takes the technical and organisational measures in Annex 2 and keeps them up to date. It may change
them if the level of security stays the same or improves.

## 5. Sub-processors

5.1 The controller authorises the sub-processors in Annex 3. The processor tells the controller at least [30] days
before adding or replacing one, by email to the owners and on the sub-processors page. The controller may object for
good reason; if no solution is found, the controller may end the contract.

5.2 The processor imposes the same data protection obligations on each sub-processor.

## 6. Assistance

6.1 The processor helps the controller to answer requests of data subjects, mainly through the dashboard's exports
and deletions by visitor criteria, and otherwise on request.

6.2 The processor helps with security, breach notification, impact assessments and prior consultation as far as
the information it has allows, under Articles 32 to 36 GDPR.

## 7. Personal data breaches

The processor tells the controller without undue delay, and within [24/48] hours of becoming aware of it, about a
breach affecting the controller's data, with the information Article 33(3) GDPR requires as far as available.

## 8. Audits

The processor makes available the information needed to show compliance, in particular this agreement's annexes,
summaries of security reviews and penetration tests [once available], and allows audits by the controller or an
auditor it appoints, with reasonable notice, at most [once a year] unless there is a breach.

## 9. Deletion and return

At the end of the service, or earlier on the controller's request, the processor deletes the data: invisible at once,
deleted from the live systems within 7 days and from backups within 30 days. The controller can export the data
beforehand in the dashboard. Aggregated daily event counts per website, which contain no visitor data, are kept as
billing records for [period].

## 10. Liability and order of precedence

Liability follows the terms of service and Article 82 GDPR. Where this agreement and the terms differ on data
protection, this agreement prevails.

---

## Annex 1: Description of the processing

| | |
| --- | --- |
| Data subjects | Visitors of the controller's websites and apps |
| Categories of data | Per event: page address without the query string (except UTM parameters), referrer, event name and the properties the controller sends, country (region and city only with a city-level database and the controller's setting), browser, operating system and device type, a visitor hash valid for one day. Processed in memory only and never stored: IP address and user agent |
| Special categories | None intended. The controller must not send them |
| Nature and purpose | Collecting, storing and aggregating events to produce web analytics reports for the controller |
| Retention | 24 months by default; the controller can choose 1, 3, 6 or 12 months |
| Location | EU |

## Annex 2: Technical and organisational measures

- **Data minimisation:** no cookies or storage on the visitor's device; IP address and user agent used in memory only
  (tested automatically); a visitor hash with a salt that changes daily and is deleted about an hour after the day
  ends; query strings removed.
- **Encryption:** TLS for all connections from the internet; backups encrypted before they leave the server.
- **Access control:** sign-in through an identity provider with second factors; owners can require them for all
  members; roles (viewer, editor, admin, owner); staff access only through time-limited grants by the customer, with a
  second factor, recorded in the customer's audit log.
- **Separation:** every request is checked against the caller's organization; automated tests verify that no
  organization can read another's data.
- **Integrity and audit:** an audit log of changes for each organization and of staff actions.
- **Availability:** nightly backups kept 30 days in another location, point-in-time recovery of the main database for
  30 days, monitoring and alerts, documented incident runbooks.
- **Deletion:** deletions by site, account or visitor criteria with the time limits in section 9.
- **Secure development:** code review, automated tests, dependency and image scanning, signed images with a software
  bill of materials. [An external penetration test before the commercial launch, #403.]

## Annex 3: Sub-processors

| Purpose | Provider | Location | Data |
| --- | --- | --- | --- |
| Servers and backups | [Hosting provider, for example Hetzner Online GmbH] | [Germany / EU] | All data |
| Sign-in for dashboard users | Zitadel, run by the processor on its own servers | As the servers | Dashboard users only |
| Emails to dashboard users | Brevo (Sendinblue SAS) | France | Dashboard users' email addresses |
| Payments | Stripe [entity] | [EU entity; transfers as Stripe's DPA states] | Billing contacts of paying organizations |

Visitors' events are processed on the processor's own servers only, and by no other sub-processor.
