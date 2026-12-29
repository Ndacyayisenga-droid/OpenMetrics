# Delete data

Delete part of a website's data, for example spoofed traffic on some days, a test environment, or events that carried
an email address by mistake. To delete all of it, remove the website; to delete an organization with all its websites,
see [Organizations](../use/organizations.md#delete-an-organization); to delete everything, delete your account.

## Delete events

Open **Settings → Data**, choose the website in the site selector, and fill in **Delete data**. Owners and admins can
delete data; other members see the deletions.

Choose any of these criteria; an event is deleted when it matches all of them:

- an **environment**;
- a **range of dates**, in the website's timezone, from, to or both;
- an **event name**;
- a **property and its value**: a property path such as `email` or `user.email`, and the value (a text, a number, a
  boolean, or an element of a list).

The form shows what will be deleted and asks for confirmation. Then the list shows each deletion with its state:

| State | Meaning |
| --- | --- |
| Requested, Scheduled | Accepted. The events are already hidden from every report, within about a minute. |
| Running, Verifying | The events are being deleted from the databases, then checked. |
| Completed | Nothing matching is left in the live databases. |

A deletion completes within 7 days, usually the next night. It can't be cancelled or undone, and a website can have
up to 20 deletions in progress.

Only events received **before** the request are deleted: events that arrive later are kept, even if they match.
The daily totals of the affected days are computed again without the deleted events.

## Delete an environment

Deleting an environment other than production with the API
(`DELETE /api/v1/sites/{site_id}/environments/{environment}`) removes it and its tracking key at once. Its events
are hidden everywhere within a few minutes and deleted the same way, within 7 days. Events sent with the old key in the minute before every server stops accepting
it are deleted too.

## With the API

API keys can't delete data yet: the app does it through the Management API as the signed-in member
(`POST /api/v1/sites/{site_id}/deletion-requests`, tag *Deletion requests* of the
[OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml)).

## What it doesn't cover

Deleted data stays in backups until they expire, within 30 days; files you exported earlier keep what they had; the
usage counts for invoices are kept. [Data guarantees](guarantees.md) explains each of these.

Each deletion and each step of its processing is recorded in the audit log, without the property value.
