# Data guarantees

What happens to your data, and when: how long it is kept, what deleting it does, and what deletion can't reach. The
pages of this section explain each part; this page states the promises in one place.

## Deletion

When you delete data, by removing a website (**Websites**, the website's settings, **Danger zone**), deleting your
account (**Settings → General**) or
[deleting part of a website's data](delete-data.md), it is:

- **invisible in the product immediately** (partial deletions: within about a minute);
- **deleted from the live databases within 7 days**, and a check then confirms that nothing matching is left;
- **gone from backups when they expire, within 30 days.**

Only events received before you asked are deleted, and a deletion can't be cancelled or undone. Removing a website
also deletes its export files, and its tracking key stops working at once.

## Retention

Events and daily totals are kept for the website's [retention period](retention.md): 24 months, or 1, 3, 6 or 12
months if you choose less. Older data is hidden from reports at once and deleted from the live databases within a day.
Raising the period again keeps only the data that still exists.

## What deletion doesn't cover

- **Backups** are never edited. Deleted data stays in them until they expire, within 30 days, and is not used in the
  meantime. If a backup is ever restored, every deletion made after it is carried out again, and every retention
  period lowered after it is set again, before the service runs: nothing you deleted comes back.
- **Downloaded exports** are outside our control. A [file you exported](export-data.md) is deleted from our storage
  7 days after it was ready, or when the website is removed, and its download link stops working then; copies already
  downloaded stay wherever they were saved. A partial deletion doesn't change files exported before it.
- **Emails already sent**, such as [email reports](../use/email-reports.md), stay in the recipients' inboxes.
- **The usage counts for invoices** (billable events per day and website) are kept, because billing records must be
  kept by law. They contain no data about visitors.
- **The audit log** keeps a record of each deletion: who asked, when, the criteria and each step. It never records a
  deleted property value. The value itself is kept with the deletion for 35 days after it completes, so that a
  restore from a backup can delete the same events again, and is then cleared.

## Visitors can't be recognised later

Visitors are counted with a daily hash of their IP address and browser, computed with a secret that is deleted about
an hour after the day ends. After that nobody, including us, can compute the same hash again. IP addresses are never
stored. [Privacy](../privacy.md) explains this and what is stored.

## Backups

The databases are backed up every night, encrypted, to a second location in the EU, and backups are kept for 30
days. If a server is lost, the data since the last backup, up to 24 hours, can be lost with it.
