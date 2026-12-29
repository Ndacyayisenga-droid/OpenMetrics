# Data guarantees

What happens to your data, and when: when an event counts as received, how long it is kept, what deleting it does,
and what deletion can't reach. The pages of this section explain each part; this page states the promises in one
place.

## Delivery

### When an event counts as received

Open Metrics answers a tracking request with `202 Accepted` only after each accepted event has passed the checks and
the database has confirmed that it is written. An accepted event survives a restart of the service. The answer lists
which events were accepted and which were refused, with the reason; one wrong event doesn't refuse the others.

When the database can't take events, Open Metrics answers `503 Service Unavailable` with a `Retry-After` header and
accepts nothing. It never keeps events in memory to write them later, because they would be lost in a restart after
it had said they were received. New versions are deployed without interrupting the tracking endpoint.

### Duplicates

Every event carries an ID that stays the same when it is sent again. Open Metrics recognises events it accepted in the
last 15 minutes and doesn't store them twice, and every metric counts each event ID once. This removes the duplicates
that retries cause. There is no promise of exactly-once delivery: each event is counted once as far as it can be
recognised.

### From the browser: best effort

- While the page is open, the script sends events with `fetch`. After a network error, `429` or `503` it tries again
  up to 3 times, after 1, 2 and 4 seconds, with the same event ID. Events refused as wrong are not sent again.
- When the visitor leaves or hides the page, the script hands the remaining events to the browser with `sendBeacon`.
  The browser sends them after the page is gone, but the script can't see the answer, so they can't be retried.
- The script keeps no queue on the visitor's device, so an event that couldn't be sent is not sent on a later visit.
- Ad blockers, network failures, tabs closed early and browsers that cancel requests lose some events.

Browser numbers are therefore slightly lower than the real traffic. A [first-party proxy](../integrate/proxy.md)
avoids many ad blockers. Events [from your server](../integrate/server.md#how-delivery-works) are retried for longer.

## Deletion {#deletion}

When you delete data, by removing a website (**Websites**, the website's settings, **Danger zone**), deleting your
account (**Settings → General**) or
[deleting part of a website's data](delete-data.md), it is:

- **invisible in the product immediately** (partial deletions: within about a minute);
- **deleted from the live databases within 7 days**, and a check then confirms that nothing matching is left;
- **gone from backups when they expire, within 30 days.**

Only events received before you asked are deleted, and a deletion can't be cancelled or undone, except an account
deletion during its first day (below). Removing a website also deletes its export files, and its tracking key stops
working at once.

### Deleting your account

You are signed out and the account is blocked at once. For one day, support can still cancel the deletion if you ask.
After that, the organizations you are the only member of are deleted, with their websites, as above. Your sign-in at
the sign-in provider is not deleted with the account yet: signing in again later starts a new, empty account. Ask
support to remove the sign-in too.

While an organization you are the only member of still has a paid subscription that renews, the account can't be
deleted: cancel the subscription under **Billing & Usage** first. A subscription set to end at the end of its period
doesn't stop the deletion, and nothing more is charged.

## Retention {#retention}

Events and daily totals are kept for the website's [retention period](retention.md): 24 months, or 1, 3, 6 or 12
months if you choose less. Older data is hidden from reports at once and deleted from the live databases within a day.
Raising the period again keeps only the data that still exists.

## What deletion doesn't cover {#kept}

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
