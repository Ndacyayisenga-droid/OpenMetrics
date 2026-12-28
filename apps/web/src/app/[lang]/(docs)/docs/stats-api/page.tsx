import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";
import { operationExamples } from "@openmetrics/api-client";
import { CodeBlock, Prose } from "@/components/docs/Prose";
import { STATS_OPERATIONS } from "@/components/docs/stats-api";
import { Skeleton } from "@/components/ui/skeleton";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { publicApiUrl } from "@/lib/tracking-snippet";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.statsApi.title") };
}

// The public Stats API of docs/ARCHITECTURE.md sections 10.1 and 10.2 (#117). The operations and the example come
// from contracts/openapi.yaml; the limits are those of the keys module (openmetrics.keys) and of every stats query.

const EXAMPLE = JSON.stringify(operationExamples.getStatsAggregate.examples.last30, null, 2);

function request(url: string): string {
  return `curl "${url}/api/v1/sites/SITE_ID/stats/aggregate?range=30d" \\
  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"`;
}

/** The request with this deployment's API address, read at request time (src/lib/tracking-snippet.ts). */
async function Request() {
  await connection();
  return <CodeBlock label={t("docs.statsApi.request")}>{request(publicApiUrl())}</CodeBlock>;
}

export default async function StatsApiPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.statsApi.title")}</h1>
      <p className="text-muted-foreground">{t("docs.statsApi.summary")}</p>
      <p>
        The Stats API returns the numbers of the dashboard and the reports as JSON, so your own servers can put them into
        reports, spreadsheets or other tools. It reads with a secret API key; nothing about the request is personal.
      </p>

      <h2 id="keys">Create a key</h2>
      <ol>
        <li>
          On <Link href="/developers">API &amp; SDKs</Link>, an owner or admin of the organization creates a key with the scope{" "}
          <code>stats:read</code> (read statistics).
        </li>
        <li>
          Copy the secret (<code>om_sk_…</code>): it is shown only once. Keep it on your servers, for example in an environment
          variable. Never put it into a web page, a mobile app or a code repository.
        </li>
      </ol>
      <p>
        A key reads every website of its organization. A key with only <code>events:write</code>, which servers use to send
        events, cannot read statistics, and neither can one with only <code>schemas:read</code>, which the{" "}
        <code>openmetrics</code> command line tool uses to read event schemas. Revoke a key on the same page; it stops working with the next request. After rotating, the
        previous secret keeps working for the grace period you chose.
      </p>

      <h2 id="requests">Send a request</h2>
      <p>
        Send the key in the <code>Authorization</code> header, with the scheme <code>Bearer</code>. The website&apos;s ID is the{" "}
        <code>site</code> value in the dashboard&apos;s address.
      </p>
      <Suspense fallback={<Skeleton className="h-16 w-full" />}>
        <Request />
      </Suspense>
      <p>The answer for the last 30 days, with the totals of the dashboard cards:</p>
      <CodeBlock label={t("docs.statsApi.response")}>{EXAMPLE}</CodeBlock>

      <h2 id="endpoints">Endpoints</h2>
      <p>
        Every endpoint is a <code>GET</code> request for one website. They take the same parameters as the dashboard:{" "}
        <code>environment</code> (default <code>production</code>), <code>range</code> (<code>today</code>,{" "}
        <code>yesterday</code>, <code>7d</code>, <code>30d</code>, <code>90d</code>, <code>month</code>, <code>last_month</code>{" "}
        or <code>custom</code> with <code>from</code> and <code>to</code>, dates in the website&apos;s timezone) and up to five{" "}
        <code>filter</code> parameters such as <code>country:is:DE</code>. Metric names and definitions are those of the{" "}
        <Link href="/docs/glossary">metric glossary</Link>.
      </p>
      <table className="[&_code]:[overflow-wrap:anywhere]">
        <thead>
          <tr>
            <th scope="col">Path</th>
            <th scope="col">Returns</th>
          </tr>
        </thead>
        <tbody>
          {STATS_OPERATIONS.map((operation) => (
            <tr key={operation.id}>
              <td>
                <code>{operation.path}</code>
              </td>
              <td>{operation.description}</td>
            </tr>
          ))}
        </tbody>
      </table>

      <h2 id="limits">Limits</h2>
      <ul>
        <li>
          600 requests per minute for each key. Every answer carries <code>RateLimit-Limit</code>,{" "}
          <code>RateLimit-Remaining</code> and <code>RateLimit-Reset</code> (seconds until the minute ends).
        </li>
        <li>At most 4 requests of one key at the same time; wait for an answer before sending more.</li>
        <li>
          Each query may run for 5 seconds and read a limited amount of data. A query over the limit is refused; ask for a shorter
          range or fewer filters.
        </li>
        <li>Answers are cached for 10 seconds, so asking more often returns the same numbers.</li>
      </ul>

      <h2 id="errors">Errors</h2>
      <p>
        Errors are JSON problem details (<code>application/problem+json</code>) with a <code>code</code> and a{" "}
        <code>request_id</code> to quote when you contact support.
      </p>
      <table className="[&_code]:[overflow-wrap:anywhere]">
        <thead>
          <tr>
            <th scope="col">Status and code</th>
            <th scope="col">Meaning</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>
              <code>401 unauthenticated</code>
            </td>
            <td>The key is unknown, revoked or a previous secret whose grace period ended, or it was sent to an endpoint outside the Stats API.</td>
          </tr>
          <tr>
            <td>
              <code>403 insufficient_scope</code>
            </td>
            <td>The key does not have <code>stats:read</code>.</td>
          </tr>
          <tr>
            <td>
              <code>404 not_found</code>
            </td>
            <td>The website, environment or funnel does not exist, or belongs to another organization.</td>
          </tr>
          <tr>
            <td>
              <code>422</code>
            </td>
            <td>
              A parameter is invalid (<code>validation_failed</code>, with the parameter), or the query would read too much data (
              <code>query_too_expensive</code>).
            </td>
          </tr>
          <tr>
            <td>
              <code>429 rate_limited</code>
            </td>
            <td>Too many requests, or too many at the same time. Retry after the seconds in <code>Retry-After</code>.</td>
          </tr>
          <tr>
            <td>
              <code>503 service_unavailable</code>
            </td>
            <td>The service cannot answer right now. Retry after the seconds in <code>Retry-After</code>.</td>
          </tr>
        </tbody>
      </table>
    </Prose>
  );
}
