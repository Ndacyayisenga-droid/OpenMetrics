# Legal documents

The terms of service, the privacy policy, the data processing agreement (DPA) and the sub-processor list are to
be published on the website (`/terms`, `/privacy`, `/dpa`, `/subprocessors`). There is no website yet
([issues.md](../../issues.md), entry 101), and counsel has not approved the texts (#401). The processing description for customers' own
records is [privacy-assessment.md](privacy-assessment.md).
Drafts of the texts, prepared for counsel's review, are in [drafts/](drafts/README.md).

## Accepting the terms

The dashboard asks every user to accept the current version of the terms of service, with the privacy policy and,
for their organization, the DPA they refer to (#401):

- The version is the backend's `openmetrics.terms.version` (`TERMS_VERSION` in the deploy files), for example the
  date the terms were published. **Unset, nothing is asked**: the default until counsel has approved the texts, and in
  development.
- A user who has not accepted the current version gets `403 terms_not_accepted` from their organizations' operations
  (except reading an organization, listing them and leaving one), and the dashboard sends them to `/terms`. That page
  links to the documents on the website (`WEBSITE_URL` of the web app) and records the acceptance with
  `POST /api/v1/me/terms`. A new user sees it right after sign-up.
- The backend stores the user, the version and the time in `terms_acceptances` (migration V52). Settings → General →
  *Legal* shows the user the version they accepted and when.
- Changing the version asks everyone again; the rows of earlier versions stay. The rows go when the account is
  deleted.
- API keys are not affected: they belong to an organization whose members accepted the terms.

To find who accepted what:

```sql
SELECT u.email, t.version, t.accepted_at
FROM terms_acceptances t JOIN users u ON u.id = t.user_id
ORDER BY t.accepted_at DESC;
```

## Publishing a new version

1. Counsel approves the text. Record the approval (who, when, which version) in this file under "Approvals".
2. Put the text on the website's page and give it the version and its date.
3. Tell paid customers by email what changed, as the terms require, before the new version applies.
4. Set `TERMS_VERSION` to the new version on staging, check `/terms`, then on production. From then on every user
   is asked once.

## Approvals

None yet. The texts are drafts until counsel has approved them (issues.md).
