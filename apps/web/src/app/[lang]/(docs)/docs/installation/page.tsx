import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";
import { SnippetTabs } from "@/components/developers/CodeSnippets";
import { CodeBlock, Prose } from "@/components/docs/Prose";
import { Skeleton } from "@/components/ui/skeleton";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { debugSnippet, packageApiUrl, packageSnippets, serverSnippet, snippetConfig, trackingSnippets } from "@/lib/tracking-snippet";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.installation.title") };
}

const KEY = "om_pk_YOUR_KEY";

/** The debug build's snippet with this deployment's addresses, read at request time. */
async function DebugSnippet() {
  await connection();
  return <CodeBlock label="Debug build snippet">{debugSnippet(KEY)}</CodeBlock>;
}

const DEBUG_OUTPUT = `Open Metrics: debug build, key om_pk_YOUR_KEY, events go to https://…/t/v1/events
Open Metrics: sending "signup" [{…}]
Open Metrics: "signup" rejected (422): schema_violation at /events/0/properties/plan: …
Open Metrics: sending "pageview" [{…}]
Open Metrics: "pageview" accepted (202)`;

/** The snippets with this deployment's script and ingest addresses, read at request time (src/lib/tracking-snippet.ts). */
async function Snippets() {
  await connection();
  return <SnippetTabs snippets={trackingSnippets(KEY, snippetConfig())} />;
}

/** The npm packages with this deployment's ingest address, read at request time. */
async function Packages() {
  await connection();
  return <SnippetTabs snippets={packageSnippets(KEY, packageApiUrl())} label="npm packages" />;
}

/** The Node.js SDK with this deployment's ingest address, read at request time. */
async function ServerSnippet() {
  await connection();
  return <CodeBlock label="Node.js server">{serverSnippet(KEY, packageApiUrl())}</CodeBlock>;
}

const STUB = `<script>
  window.openmetrics = window.openmetrics || { q: [], track: function () { this.q.push(arguments); } };
</script>`;

const EVENT = `window.openmetrics.track("signup", { plan: "pro", seats: 3 });`;

const REVENUE = `window.openmetrics.track(
  "purchase",
  { order: "1042" },
  { revenue: { amount: "49.99", currency: "EUR" } },
);`;

const REFUND = `window.openmetrics.track(
  "refund",
  { order: "1042" },
  { revenue: { amount: "49.99", currency: "EUR" } },
);`;

const OPT_INS = `<script defer src="…" data-key="om_pk_…"
  data-outbound data-downloads="pdf,zip,csv" data-404 data-scroll></script>`;

const CSP = `script-src 'self' https://<script address>;
connect-src 'self' https://<ingest address>;`;

export default async function InstallationPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.installation.title")}</h1>
      <p className="text-muted-foreground">{t("docs.installation.summary")}</p>

      <h2 id="add-website">1. Add your website</h2>
      <p>
        In the dashboard, open <strong>Websites</strong> and choose <strong>Add Website</strong>, or follow the onboarding after
        you sign up. Enter the domain your pages are served from. Open Metrics accepts events only from the domains you list for
        a website, between 1 and 20; add more under the website&apos;s settings. To try the script on your own computer, add{" "}
        <code>localhost</code> as a domain.
      </p>
      <p>Every website has a tracking key that starts with <code>om_pk_</code>. It is public: it identifies the website in the snippet and cannot read any data.</p>

      <h2 id="snippet">2. Add the script to every page</h2>
      <p>
        Put the snippet in the <code>&lt;head&gt;</code> of every page. The dashboard shows it with your website&apos;s key filled
        in, on the onboarding and the API &amp; SDKs page; below it has a placeholder. The script loads with <code>defer</code>, so
        it does not hold up your page, and sends a pageview as soon as it runs.
      </p>
      <Suspense fallback={<Skeleton className="h-48 w-full" />}>
        <Snippets />
      </Suspense>
      <p>
        <code>data-key</code> is required. <code>data-api</code> is the address the script sends events to; without it, the script
        sends them to the address it was loaded from.
      </p>
      <p>
        The script&apos;s address names one release of the script, and <code>integrity</code> is that release&apos;s hash: the
        browser runs the script only if it is exactly that file. A release never changes, so browsers keep it for a year. Keep
        both attributes as they are, together with <code>crossorigin=&quot;anonymous&quot;</code>, which the check needs. A
        new release of the script comes with a new snippet; the one you installed keeps working.
      </p>

      <h3 id="npm">Or install the npm package</h3>
      <p>
        Apps that bundle their JavaScript can install the tracker instead of the snippet: <code>@openmetrics/next</code> for
        Next.js (App Router and Pages Router), <code>@openmetrics/react</code> for other React apps,{" "}
        <code>@openmetrics/vue</code> for Vue 3, and <code>@openmetrics/tracker</code> for any other. They send the same
        events, start once per page (also in React&apos;s strict mode) and do nothing while rendering on the server. Use one
        way, not both, or visits are counted twice.
      </p>
      <Suspense fallback={<Skeleton className="h-48 w-full" />}>
        <Packages />
      </Suspense>
      <p>
        Custom events work the same: <code>track(name, properties, options)</code> from the package. Calls made before the
        tracker has started are sent after the first pageview. The option <code>debug</code> prints what the{" "}
        <Link href="#debug">debug build</Link> prints.
      </p>

      <h2 id="single-page-apps">Single-page apps</h2>
      <p>
        No extra code is needed for React, Next.js, Vue or other apps that change the page without reloading it. The script
        counts a pageview whenever the app navigates with <code>history.pushState</code> or the visitor goes back or forward. A{" "}
        <code>history.replaceState</code> counts only when the path changes, because apps also use it to keep filters or the
        scroll position in the address. The same page is never counted twice in a row. The React, Next.js and Vue tabs above
        add the script once, when the app starts.
      </p>

      <h2 id="custom-events">Custom events</h2>
      <p>Send an event when something happens that a pageview does not show, such as a sign-up or a click on a button:</p>
      <CodeBlock label="Custom event">{EVENT}</CodeBlock>
      <ul>
        <li>
          The name has 1 to 120 characters from <code>A–Z a–z 0–9 _ . : -</code>, for example <code>signup</code> or{" "}
          <code>checkout.completed</code>. <code>pageview</code> is reserved.
        </li>
        <li>
          Properties are optional: strings, numbers, booleans, lists and objects. Objects are flattened to dotted names (
          <code>cart.items</code>) with at most three parts. An event has at most 50 properties. Strings longer than 1,024
          characters are cut.
        </li>
        <li>A website has at most 500 event names and 2,000 property names. Events with new names beyond that are refused.</li>
        <li>
          Do not put personal data in names or properties: no email addresses, names, phone numbers or user IDs. Open Metrics
          stores properties as you send them.
        </li>
      </ul>
      <p>
        <code>track</code> returns <code>false</code> and logs a warning in the browser console when the name or the properties are
        obviously wrong; the server checks everything else. Custom events appear on the Events page.
      </p>
      <p>
        To send events before the script has loaded, add this line before the snippet. The script sends the queued events when it
        starts:
      </p>
      <CodeBlock label="Queue for events sent before the script loads">{STUB}</CodeBlock>

      <h2 id="revenue">Revenue</h2>
      <p>Attach an amount and its currency to an event, for example a purchase:</p>
      <CodeBlock label="Event with revenue">{REVENUE}</CodeBlock>
      <ul>
        <li>The amount has at most 4 decimal places. Send it as a string to keep the exact value.</li>
        <li>The currency is an upper-case ISO 4217 code such as <code>EUR</code> or <code>USD</code>.</li>
        <li>
          Reports → Conversions shows revenue in the website&apos;s reporting currency (its settings page), converted at the
          European Central Bank&apos;s reference rate of each day, and the totals in each original currency.
        </li>
      </ul>
      <p>
        Send a refund as an event named <code>refund</code> with the refunded amount, on the day of the refund; a negative
        amount on another event counts as a refund too. Net revenue is gross revenue minus refunds. Revenue figures are
        analytics, not accounting records.
      </p>
      <CodeBlock label="Refund">{REFUND}</CodeBlock>

      <h2 id="server">From your server</h2>
      <p>
        Events that happen on your server, such as a renewed subscription or a finished job, can be sent from there with{" "}
        <code>@openmetrics/node</code> (Node.js 18 or later). It needs a secret API key with the scope{" "}
        <code>events:write</code>, which an owner or admin creates on <Link href="/developers">API &amp; SDKs</Link>, and the
        website&apos;s tracking key. Keep the secret key in your server&apos;s environment, never in a browser or a code
        repository.
      </p>
      <Suspense fallback={<Skeleton className="h-48 w-full" />}>
        <ServerSnippet />
      </Suspense>
      <ul>
        <li>
          Pass the visitor&apos;s IP address and <code>User-Agent</code> (not your server&apos;s or a proxy&apos;s), so the
          event counts for the same visitor as their pageviews. Both are only used to compute that day&apos;s anonymous
          visitor and are never stored. Without them, all of your server&apos;s events of a day count as one visitor.
        </li>
        <li>
          Events are sent in batches every 5 seconds. When ingest cannot be reached, answers <code>5xx</code> or asks to slow
          down (<code>429</code>), the batch is sent again with exponential backoff, waiting at least as long as{" "}
          <code>Retry-After</code> says. Every event keeps its <code>event_id</code>, so an event that arrives twice is counted
          once. Events that ingest refuses are not sent again.
        </li>
        <li>
          Up to 1,000 events wait in memory. When that is full, the oldest is dropped; <code>onDrop</code> and{" "}
          <code>metrics()</code> report every event that was not delivered and why. Call <code>shutdown()</code> before the
          process stops, or events still in memory are lost.
        </li>
      </ul>

      <h2 id="cli">Check events before you ship</h2>
      <p>
        The <code>openmetrics</code> command line tool (<code>npm install --save-dev @openmetrics/cli</code>) checks example
        events against your event schemas in CI with <code>openmetrics validate</code>, sends test events with{" "}
        <code>openmetrics send</code>, and writes TypeScript types of your schemas with <code>openmetrics pull-types</code>,
        so a wrong property is a type error. Reading schemas needs a secret API key with the scope <code>schemas:read</code>;
        sending needs <code>events:write</code>.
      </p>

      <h2 id="automatic-events">Automatic events (opt-in)</h2>
      <p>
        The script can send some events for you. Each is off until you add its attribute to the script tag; the dashboard&apos;s
        snippet has none of them:
      </p>
      <CodeBlock label="Script tag with every automatic event">{OPT_INS}</CodeBlock>
      <ul>
        <li>
          <code>data-outbound</code>: <code>outbound_link</code> when a visitor clicks a link to another host, including another
          subdomain of yours. The property <code>url</code> has the link&apos;s address without its query and fragment.
        </li>
        <li>
          <code>data-downloads</code>: <code>file_download</code> when a visitor clicks a link to a file, with <code>url</code> as
          above. Without a value it tracks pdf, zip, gz, 7z, rar, dmg, exe, msi, pkg, deb, apk, csv, xlsx, docx, pptx, txt, epub,
          mp3, mp4 and mov files; a value such as <code>&quot;pdf,zip,csv&quot;</code> tracks only those. A file on another host
          counts as a download, not as an outbound link.
        </li>
        <li>
          <code>data-404</code>: <code>404</code> with the property <code>path</code> when the page was answered with status 404.
          Chrome, Edge and Firefox report the status to the script; Safari does not. Single-page apps, which show their own
          not-found page, can send <code>openmetrics.track(&quot;404&quot;, {"{ path: location.pathname }"})</code> themselves.
        </li>
        <li>
          <code>data-scroll</code>: <code>scroll_depth</code> when the visitor leaves a page they scrolled, with the property{" "}
          <code>depth</code>: the deepest quarter of the page they saw, 25, 50, 75 or 100. Nothing is sent for a page that was
          not scrolled or for less than a quarter.
        </li>
      </ul>
      <p>
        These are custom events: they appear on the Events page and count as Custom events. Like every event other than a
        pageview, they are engagement: a visit with one of them is not a bounce, and a <code>scroll_depth</code> sent when the
        visitor leaves makes the visit longer.
      </p>

      <h2 id="environments">Staging and development</h2>
      <p>
        To keep test events out of your numbers, add an environment such as <code>staging</code> in the website&apos;s settings,
        under Tracking key. Each environment has its own key: use it in the snippet of your staging or development site, and
        its events are stored apart from production. The dashboard and reports show production until you choose another
        environment in the environment menu next to the date range; the choice is kept in the address, so a link shows the same
        environment. A website can have up to 10 environments.
      </p>

      <h2 id="content-security-policy">Content Security Policy</h2>
      <p>
        If your website sends a Content Security Policy, allow the address of the script in <code>script-src</code> and the
        address events go to (<code>data-api</code>) in <code>connect-src</code>:
      </p>
      <CodeBlock label="Content Security Policy directives">{CSP}</CodeBlock>

      <h2 id="check">Check that it works</h2>
      <p>
        Open a page of your website. The onboarding shows when the first event has arrived, and the Websites page shows
        <strong> Receiving events</strong> for a website that sent events in the last 24 hours. If nothing arrives, check that the
        page&apos;s domain is one of the website&apos;s domains, that the key in the snippet is the website&apos;s current key (it
        changes when you rotate it), and the browser console for warnings. The{" "}
        <Link href="#debug">debug build</Link> shows what ingest answers.
      </p>
      <p>
        Some visitors&apos; events never arrive, for example when an ad blocker stops the script or the tab closes too early. A{" "}
        <Link href="/docs/proxy">first-party proxy</Link> on your own domain avoids many ad blockers.{" "}
        <Link href="/docs/guarantees">Delivery and deletion guarantees</Link> explains what Open Metrics promises. What the script
        sends and what is stored is described in <Link href="/docs/privacy">Privacy and data processing</Link>.
      </p>

      <h2 id="debug">Debug mode</h2>
      <p>
        The script has a debug build that prints to the browser console every event it sends, ingest&apos;s answer and its
        retries. A rejected event is printed with the same reason code, field and detail as in the API&apos;s answer, which the{" "}
        <Link href="/explorer">Event Explorer</Link> also lists under Rejected. To use it, swap the snippet for this one while
        you debug, with your key:
      </p>
      <Suspense fallback={<Skeleton className="h-28 w-full" />}>
        <DebugSnippet />
      </Suspense>
      <p>The console then shows lines such as:</p>
      <CodeBlock label="Debug output">{DEBUG_OUTPUT}</CodeBlock>
      <p>
        The debug build is larger and talkative, so put the regular snippet back before you publish. Events sent with{" "}
        <code>sendBeacon</code> when a page closes are printed too, but their answer cannot be read. To try events without a
        website, use the <Link href="/playground">Playground</Link>.
      </p>
    </Prose>
  );
}
