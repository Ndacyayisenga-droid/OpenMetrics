# Incidents and on-call

What happens when something breaks, written for a service run by one developer. The monitoring is in
[operations.md](operations.md), the backups in [backups.md](backups.md), the servers in
[production.md](production.md) and [infrastructure.md](infrastructure.md).

## On-call, honestly

One developer runs Open Metrics. There is no second person on call and no 24/7 rotation. Promise customers only
this, on the terms and the status page:

| | Expectation |
| --- | --- |
| Hours | Working days, 09:00 to 18:00 Central European Time. Outside them, alerts are read at the next start, and when the developer happens to see them |
| First response | Within 4 working hours to an alert or a support request about an outage |
| What keeps running unattended | Event collection retries in the browser (the tracker) and in the queue. Backups and WAL uploads run on their own, and the uptime check and the alerts keep notifying |
| Planned absences | Announced on the status page beforehand. Paid customers get an email a week ahead |
| Holiday cover | None yet. Before more than one paid customer depends on the service, name a second person with access to the servers, the password manager and the backup key, and walk them through this page |

Data is safe longer than the service is available: PostgreSQL can be recovered to any second of the last 30 days,
ClickHouse to any night. A day of downtime loses the events sent during it, but no data that was already stored.

## Signals

| Signal | Where it arrives |
| --- | --- |
| Uptime alert | An open issue "Uptime alert: … is down" in the repository, which notifies its watchers |
| Prometheus alerts | Email to `ALERTS_EMAIL_TO` ([operations.md](operations.md), "Alerts") |
| Errors | The Sentry-compatible project |
| Backup or WAL failures | The `backup` container's log, lines with `FAILED` |
| Customers | The support address on the website ([support.md](support.md)) |

## During an incident

1. **Acknowledge.** If a component is down for more than a few minutes, add an incident note to the status page
   ([operations.md](operations.md), "Status page") and say what visitors notice.
2. **Stabilize first, investigate later.** Use the runbook below that matches. Roll back before you debug a bad deploy.
3. **Keep a timeline** in the incident's GitHub issue: when it started, what was seen, what was done, when it was
   resolved.
4. **Resolve.** Set the note's end time. Write the follow-up (below) within two working days.

**Severity:** *critical* when event collection or sign-in is down for everyone, or data may be lost or exposed;
*major* when a component is degraded or one customer is down; *minor* otherwise. Critical ones also get an email to
paid customers once resolved.

## Runbooks

### The dashboard or event collection is down

1. `docker ps -a --filter name=openmetrics-prod` on the server: is a container restarting, unhealthy or stopped?
2. Read the failing service's log (`docker logs --tail 200 <container>`).
3. If the last deploy caused it, roll back (next runbook). If a database is down, see "A database will not start".
4. If the server itself is unreachable, check the Hetzner console. If it is lost, recreate it
   ([infrastructure.md](infrastructure.md), "Recreating production").

### A deploy went wrong

Deploy the previous release again: *Actions* → *Deploy to production* → *Run workflow* on the previous tag
([production.md](production.md), "Deploying from GitHub"). Migrations are expand-only, so the previous version works
with the new schema. If a migration damaged data, recover PostgreSQL to the second before it (next runbooks).

### Data was damaged or deleted by mistake

- **PostgreSQL (accounts, sites, settings, billing):** point-in-time recovery to the last good second
  ([backups.md](backups.md), "Point-in-time recovery"). Take the second from the audit log or the deploy log.
- **ClickHouse (events):** restore the night before ([backups.md](backups.md), "Restore"). Events after that night are
  lost, so first check whether the damage is limited to one site or one day and can be repaired with a deletion
  request instead.

Both re-apply the deletion journal, so data that customers had deleted stays deleted.

### A database will not start, or the disk is full

1. `df -h` on the server. A full disk stops PostgreSQL and ClickHouse.
2. Free space: `docker image prune -a --filter until=168h`. If WAL uploads failed, the `postgres-wal` volume grows
   until `BACKUP_WAL_MAX_MB`. Fix the upload (the `backup` log says why) rather than deleting WAL files by hand.
3. If space is still short, grow the server's disk in the Hetzner console or move to a larger server type in
   `infra/tofu`.
4. A database that still will not start after that: restore it to a new volume, or recover PostgreSQL to a point in
   time, rather than repairing files by hand.

### Backups or WAL uploads fail

The `backup` log names the failing step. The usual causes are expired storage credentials, a full bucket or the
storage provider being down. WAL waits on the volume and is retried every minute. If WAL was dropped (the log says so),
take a base backup as soon as uploads work again: `docker compose ... run --rm backup backup.sh`.

### Emails are not delivered

Check the provider's dashboard (Brevo) for bounces and blocks, and the backend log for `Job email-delivery … failed`.
Verification emails come from Zitadel, everything else from the backend ([production.md](production.md), "Email").
A delivery is retried for about an hour, then the job fails and reports to error tracking.
If only one person gets nothing, the backend may have suppressed their address after a bounce or a spam complaint:
the log says `Dropped the … email of job …`. Lift it with the SQL in [production.md](production.md), "Bounces and complaints".

### Billing webhooks fail

Stripe retries a webhook for up to three days. Check the endpoint's deliveries in the Stripe dashboard and the
backend log, fix the cause, then resend the failed events from the dashboard. The backend applies each event once, so
resending is safe.

### A secret leaked, or someone got in who should not have

This is critical, whatever else is going on.

1. **Contain:** rotate the leaked secret at its source. That means the database passwords in `prod.env` (and restart),
   the identity provider's client secret (`ROTATE_SECRET=1`, [identity.md](identity.md)), the storage keys, the Stripe
   key, the SMTP key or the deploy SSH key. Revoke staff access in Zitadel. A customer's leaked API key is revoked in
   their settings; suspend abusive collection in the admin console ([admin.md](admin.md)).
2. **Find out what was reached:** the audit log, the admin audit, the provider's access logs.
3. **Notify:** if personal data may have been exposed, the controller customers must be told without undue delay so
   they can meet the GDPR's 72 hours; the supervisory authority must be told for our own data. Follow
   [SECURITY.md](../SECURITY.md) for reports from outside.
4. Write the follow-up, and publish a summary if customers were affected.

## Follow-up

For every critical or major incident, write in its issue:

- what happened, with the timeline;
- the impact: who noticed what, for how long, and whether data was lost;
- why it happened, and why it was not caught earlier;
- what changes, each as an issue.

Keep it blameless: the question is what made the mistake easy, not who made it.

## Rehearsals

Rehearse one incident at least every quarter, on staging or with the drills, and record it here. A rehearsal counts
when someone follows this page without help, against the clock.

| Date | Scenario | Where | Time to recover | Findings |
| --- | --- | --- | --- | --- |
| 2026-12-28 | A bad change to PostgreSQL: recover to the second before it, with point-in-time recovery, after a full backup cycle | Locally, `deploy/test-backup.sh` (#399) | 13 s for the recovery itself; the full procedure was not timed | The procedure in backups.md worked as written. The kept data directory doubles the disk use until it is deleted, so delete it after checking |

The first rehearsal on staging, by the owner following this page, is issues.md entry 106.
