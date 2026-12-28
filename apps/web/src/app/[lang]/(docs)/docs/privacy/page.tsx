import type { Metadata } from "next";
import Link from "next/link";
import { CodeBlock, Prose, WideTable } from "@/components/docs/Prose";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.privacy.title") };
}

// What this page may say is fixed by docs/ARCHITECTURE.md section 15.4: exactly what is processed, for how long and
// why, and no claim that the data is anonymous, that Open Metrics is "GDPR compliant" or that consent is never
// needed. privacy.test.tsx checks both.

const HASH = `visitor_id = HMAC-SHA256(salt[website, local date], IP address ‖ user agent), first 64 bits`;

export default async function PrivacyPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.privacy.title")}</h1>
      <p className="text-muted-foreground">{t("docs.privacy.summary")}</p>

      <p>
        Open Metrics is designed to process as little personal data about your visitors as it can and still count them. This
        page describes what the tracking script sends, what the service does with it, how long it keeps it and why. It is a
        description of the method, not legal advice.
      </p>

      <h2 id="summary">In short</h2>
      <ul>
        <li>No cookies, and nothing else stored on the visitor&apos;s device (no local storage, no fingerprinting script).</li>
        <li>IP addresses and user agents are used in memory and never stored.</li>
        <li>A visitor is recognised only within one day, through a hash with a salt that changes every day and is deleted within about an hour after the day ends.</li>
        <li>Location is stored at country level. Region and city are stored only when the server has a city-level database, and are approximate. Query strings are removed from addresses, except the five UTM campaign parameters.</li>
        <li>Event data is kept for 24 months, then deleted. A website can keep it for less: 1, 3, 6 or 12 months.</li>
      </ul>

      <h2 id="sent">What the script sends</h2>
      <p>For every pageview or custom event, the script sends:</p>
      <ul>
        <li>the address of the page, and the address of the page the visitor came from (the referrer), if the browser gives one;</li>
        <li>the event&apos;s name, and for custom events the properties and revenue your website adds;</li>
        <li>a random event ID, so a retried event is counted once.</li>
      </ul>
      <p>
        As with every request on the internet, the visitor&apos;s IP address and the browser&apos;s user agent reach the server with
        it. The script reads nothing else from the browser and sets nothing in it.
      </p>

      <h2 id="processing">What is processed, why and for how long</h2>
      <WideTable>
        <table>
          <thead>
            <tr>
              <th scope="col">Data</th>
              <th scope="col">Used for</th>
              <th scope="col">Kept</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <th scope="row">IP address</th>
              <td>Looking up the location (with a database on the server; the address is not sent anywhere), the visitor hash below, and rate limits against abuse.</td>
              <td>Only in memory while the request is handled; never stored or logged.</td>
            </tr>
            <tr>
              <th scope="row">User agent</th>
              <td>Browser, operating system and device type (desktop, mobile, tablet); recognising bots, whose events are not counted; the visitor hash below.</td>
              <td>The text itself only in memory. Browser and operating system with their major version, the device type and the bot mark: 24 months.</td>
            </tr>
            <tr>
              <th scope="row">Page address</th>
              <td>Top pages and campaigns.</td>
              <td>Domain, path and the <code>utm_source</code>, <code>utm_medium</code>, <code>utm_campaign</code>, <code>utm_term</code> and <code>utm_content</code> parameters: 24 months. The rest of the query string and the fragment are removed before storage, because they often contain email addresses, tokens or search terms.</td>
            </tr>
            <tr>
              <th scope="row">Referrer</th>
              <td>Where visitors come from.</td>
              <td>Domain and path: 24 months. Query string and fragment are removed.</td>
            </tr>
            <tr>
              <th scope="row">Country, region, city</th>
              <td>The countries card and Reports → Locations.</td>
              <td>24 months. Region and city only with a city-level database (see below). Never coordinates, postal codes or street addresses.</td>
            </tr>
            <tr>
              <th scope="row">Visitor hash</th>
              <td>Counting visitors per day.</td>
              <td>24 months, with each event.</td>
            </tr>
            <tr>
              <th scope="row">Event name, properties, revenue</th>
              <td>Custom events and revenue reports.</td>
              <td>As your website sends them: 24 months.</td>
            </tr>
          </tbody>
        </table>
      </WideTable>
      <h3 id="location-precision">How precise the location is</h3>
      <p>
        The location comes from looking up the IP address in a GeoIP database (DB-IP) on the server, when the event is
        received. Only the result is kept: the two-letter country code and, with a city-level database, the English names
        of the region (state or province) and the city. The country is usually right. The region and city are often where
        the visitor&apos;s internet provider routes its traffic, which can be a city tens or hundreds of kilometres away;
        visitors on mobile networks, VPNs or company networks can appear in another region or country altogether. A
        location is therefore never more precise than a city, and is not suited to locating a person.
      </p>
      <p>
        With a country-level database, which is what the standard installation uses, region and city stay empty. Without a
        country, region and city are left empty too.
      </p>
      <p>
        Daily totals built from the events are kept for as long as the events. The counts used for invoices (events per day and
        website) contain no data about visitors.
      </p>

      <h2 id="visitors">How visitors are counted</h2>
      <p>To tell visitors apart without storing anything on their device, the server computes a hash:</p>
      <CodeBlock label="Visitor hash">{HASH}</CodeBlock>
      <p>
        The salt is a secret random value for each website and each day in the website&apos;s timezone. It is deleted within
        about an hour after the day ends. After that, nobody, including us, can compute the same hash again from an IP address and
        user agent, so a visitor cannot be followed from one day to the next. Within one day, the hash links a visitor&apos;s events,
        which is what the daily visitor counts need. So that a visit does not split at midnight, a visitor who was active in the
        last 30 minutes of a day and comes back within 30 minutes keeps that day&apos;s hash until the visit ends. The <Link href="/docs/glossary">metric glossary</Link> explains what this means for the numbers.
      </p>

      <h2 id="logs">Where an IP address appears</h2>
      <p>
        The reverse proxy in front of the service sees visitors&apos; IP addresses as part of the network connection. Its logs
        record the method, address, status and duration of requests, without the client&apos;s IP address, port or headers. The
        service does not log requests to the tracking endpoint, and its application logs contain no client addresses. Automated
        tests send events with known addresses and check that none of them ends up in the databases, their logs or the
        service&apos;s and the proxy&apos;s logs.
      </p>
      <p>The service runs on servers in the European Union.</p>

      <h2 id="your-responsibility">What we do not claim</h2>
      <p>
        We do not claim that the data is anonymous, that using Open Metrics is &ldquo;GDPR compliant&rdquo; on its own, or that you
        never need your visitors&apos; consent. Whether the visitor hash counts as personal data, and whether you need consent or
        must mention Open Metrics in your privacy policy, depends on the law that applies to you and on how you use the service,
        for example on the properties you send. Make your own assessment, with legal advice where you need it.
      </p>

      <h2 id="your-account">Your account</h2>
      <p>
        For your own account, Open Metrics keeps your name and email address, which come from the sign-in provider, and your
        organization&apos;s websites and settings. Deleting your account in Settings blocks it at once and deletes them, with your
        websites&apos; data, as described in the <Link href="/docs/guarantees#deletion">deletion guarantees</Link>. Your sign-in at
        the sign-in provider is not deleted with it yet; ask support to remove it.
      </p>
      <p>
        The emails of the sign-in provider, such as verification codes and password resets, are sent through Brevo
        (Sendinblue SAS, France), which receives your email address for that purpose. Brevo counts opens and clicks of
        these emails without linking them to your address.
      </p>
    </Prose>
  );
}
