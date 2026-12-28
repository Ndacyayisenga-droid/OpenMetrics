import type { Metadata } from "next";
import Link from "next/link";
import { Prose } from "@/components/docs/Prose";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.guarantees.title") };
}

// The guarantees as approved in docs/ARCHITECTURE.md: delivery in sections 7.3 to 7.5, deletion in section 9.2
// (approved 13 December 2026). Change them there first.

export default async function GuaranteesPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.guarantees.title")}</h1>
      <p className="text-muted-foreground">{t("docs.guarantees.summary")}</p>

      <h2 id="delivery">Delivery</h2>

      <h3>When an event counts as received</h3>
      <p>
        Open Metrics answers a tracking request with <code>202 Accepted</code> only after each accepted event has passed the
        checks and the database has confirmed that it is written. The answer lists which events were accepted and which were
        refused, with a reason; one wrong event does not refuse the others. An accepted event survives a restart of the service.
      </p>
      <p>
        When the database cannot take events, the service answers <code>503 Service Unavailable</code> with a{" "}
        <code>Retry-After</code> header and accepts nothing. It does not keep events in memory to write later, because they would
        be lost if the service restarted, after it had already said they were received. New versions of the service are deployed
        without interrupting the tracking endpoint.
      </p>

      <h3>Duplicates</h3>
      <p>
        Every event carries an ID that stays the same when it is sent again. The service recognises events it accepted in the
        last 15 minutes and does not store them twice, and every metric counts each event ID once. This removes the duplicates
        that retries cause. Open Metrics does not promise exactly-once delivery: it counts each event once that it can recognise.
      </p>

      <h3>From the browser: best effort</h3>
      <ul>
        <li>
          While the page is open, the script sends events with <code>fetch</code>. After a network error, <code>429</code> or{" "}
          <code>503</code> it tries again up to 3 times, after 1, 2 and 4 seconds, with the same event ID. Events the service
          refuses as invalid are not sent again.
        </li>
        <li>
          When the visitor leaves or hides the page, the script hands the remaining events to the browser with{" "}
          <code>sendBeacon</code>. The browser sends them after the page is gone, but the script cannot see the answer, so these
          cannot be retried.
        </li>
        <li>The script keeps no queue on the visitor&apos;s device, so events that could not be sent are not sent on a later visit.</li>
        <li>Ad blockers, network failures, tabs closed early and browsers that cancel requests lose some events.</li>
      </ul>
      <p>Browser numbers are therefore slightly lower than the real traffic.</p>

      <h3>What can still be lost</h3>
      <p>
        The databases are backed up every night to a second location. If the database disk or server is lost, the events since
        the last backup, up to 24 hours, can be lost with it.
      </p>

      <h2 id="deletion">Deletion</h2>
      <p>When you delete data, it is:</p>
      <ul>
        <li><strong>invisible in the product immediately;</strong></li>
        <li><strong>deleted from the live databases within 7 days;</strong></li>
        <li><strong>gone from backups when they expire, within 30 days.</strong></li>
      </ul>

      <h3>Removing a website</h3>
      <p>
        Its tracking key stops working at once and its data disappears from every page. Its events, daily totals and settings are
        deleted from the databases within 7 days, in a nightly run; then a check confirms that nothing of the website is left.
      </p>

      <h3>Deleting your account</h3>
      <p>
        You are signed out and the account is blocked at once. For one day, support can still cancel the deletion if you ask;
        after that, your organization&apos;s websites are deleted as above. Your sign-in at the sign-in provider is not deleted
        with the account yet; ask support to remove it.
      </p>

      <h3>Deleting part of a website&apos;s data</h3>
      <p>
        Owners and admins can delete the events of an environment, a range of dates, an event name or a property value, or a
        combination of these, for example spoofed traffic or an email address sent by mistake, in Settings → Data. The matching
        events disappear
        from every page within about a minute, and the daily totals of those days are computed again without them. They are
        deleted from the databases within 7 days, and a check confirms that none is left. Only events received before the
        request are deleted, and the request cannot be cancelled.
      </p>
      <p>
        Deleting an environment other than production removes it and its tracking key at once, and deletes its events the
        same way within a few minutes, including any sent with the old key in the minute before every server stops
        accepting it.
      </p>

      <h3 id="kept">What deletion does not reach, and why</h3>
      <ul>
        <li>
          The counts used for invoices (billable events per day and website) are kept, because billing records must be kept by
          law. They contain no data about visitors.
        </li>
        <li>
          Backups are not edited. Deleted data stays in them until they expire, within 30 days, and is not used in the meantime.
          If a backup is ever restored, every deletion made after it is carried out again, and every retention period lowered
          after it is set again, before the service runs, so nothing you deleted comes back.
        </li>
        <li>
          Exported files are deleted from our storage 7 days after they are ready, or when the website is removed, and their
          download links stop working then. Copies already downloaded are outside our control, and a deletion does not change
          files exported before it.
        </li>
        <li>Emails already sent, such as scheduled reports, stay in the recipients&apos; inboxes.</li>
        <li>
          The audit log keeps a record of each deletion and its steps, without the deleted property value. The value is kept
          with the deletion for 35 days after it completes, so that a restore can delete the same events again, and is then
          cleared.
        </li>
      </ul>

      <h3 id="retention">Retention</h3>
      <p>
        Without a deletion, events and daily totals are deleted automatically 24 months after the day they belong to, or
        sooner if the website keeps less: owners and admins can choose 1, 3, 6 or 12 months in Settings → Privacy. Data
        older than that is hidden from reports at once and deleted from live systems within a day. Raising the period again
        keeps only the data that still exists, and imports only accept days within it.{" "}
        <Link href="/docs/privacy">Privacy and data processing</Link> lists what is stored.
      </p>
    </Prose>
  );
}
