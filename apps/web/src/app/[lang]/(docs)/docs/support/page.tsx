import type { Metadata } from "next";
import Link from "next/link";
import { Prose, WideTable } from "@/components/docs/Prose";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.support.title") };
}

// The support process of docs/support.md (#400), and the same as the website's support page: change all three
// together. The response times are those of docs/runbooks.md, "On-call, honestly".

const SUPPORT_EMAIL = "support@open-metrics.com";

export default async function SupportPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.support.title")}</h1>
      <p className="text-muted-foreground">{t("docs.support.summary")}</p>

      <h2 id="contact">How to reach support</h2>
      <p>
        Email <a href={`mailto:${SUPPORT_EMAIL}`}>{SUPPORT_EMAIL}</a>. It is the only support channel: there is no phone line and
        no chat. Please include the website&apos;s name, what you expected and what happened, and the <em>request ID</em> shown
        with an error message, so support can find what went wrong.
      </p>
      <ul>
        <li>Is something down? The status page shows incidents first.</li>
        <li>
          Exports and deletions you can do yourself in Settings → Data (<Link href="/docs/guarantees#deletion">how deletion works</Link>).
        </li>
        <li>Found a security vulnerability? Report it privately through GitHub, as the project&apos;s security policy describes, not by email.</li>
      </ul>

      <h2 id="response-times">When you get an answer</h2>
      <p>One developer runs Open Metrics. These times are what that person can keep:</p>
      <WideTable>
        <table>
          <tbody>
            <tr>
              <th scope="row">Hours</th>
              <td>Working days, 09:00 to 18:00 Central European Time</td>
            </tr>
            <tr>
              <th scope="row">An outage (event collection, the dashboard or sign-in down)</th>
              <td>A first answer within 4 working hours</td>
            </tr>
            <tr>
              <th scope="row">Anything else</th>
              <td>A first answer within 2 working days</td>
            </tr>
            <tr>
              <th scope="row">Absences</th>
              <td>Announced on the status page beforehand</td>
            </tr>
          </tbody>
        </table>
      </WideTable>
      <p>A first answer says what happens next. It does not promise a fix by a certain time.</p>

      <h2 id="access">When support needs to see your analytics</h2>
      <p>Support cannot see your analytics unless you allow it.</p>
      <ol>
        <li>Support asks only when it needs to see your numbers to help, and says what it will look at.</li>
        <li>
          An owner of your organization grants access in Settings → General → Support access: for one website or all of them, for
          1 hour up to 7 days. You can revoke it at any time.
        </li>
        <li>With access, support sees a website&apos;s totals and top rows, read-only. It cannot change settings, export data or act as you.</li>
        <li>Every look is recorded in your audit log (Settings → Audit log), with who looked and when.</li>
        <li>Access ends by itself when the time is up.</li>
      </ol>
      <p>
        Support never asks for passwords, two-factor codes or API keys. If someone asks you for one in the name of Open Metrics,
        do not send it.
      </p>
    </Prose>
  );
}
