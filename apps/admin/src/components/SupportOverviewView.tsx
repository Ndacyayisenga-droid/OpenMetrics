import Link from "next/link";
import { formatDate, formatDateTime, humanize } from "@/lib/format";
import { SUPPORT_RANGES, type SupportOverview, type SupportRange } from "@/lib/types";

const RANGE_LABELS: Record<SupportRange, string> = { today: "Today", "7d": "7 days", "30d": "30 days", "90d": "90 days" };

/** A site's totals and top rows, as the Admin API returns them with the customer's consent. */
export function SupportOverviewView({ overview, organizationId, range }: {
  overview: SupportOverview;
  organizationId: string;
  range: SupportRange;
}) {
  const number = (value: number) => value.toLocaleString("en-US");
  return (
    <>
      <nav aria-label="Range" className="row">
        {SUPPORT_RANGES.map((value) => (
          value === range
            ? <strong key={value} aria-current="page">{RANGE_LABELS[value]}</strong>
            : (
              <Link key={value} href={`/organizations/${organizationId}/sites/${overview.site_id}?range=${value}`}>
                {RANGE_LABELS[value]}
              </Link>
            )
        ))}
      </nav>
      <p className="mono muted">
        {overview.site_id} · {formatDate(overview.from)} to {formatDate(overview.to)} · access until{" "}
        {formatDateTime(overview.grant_expires_at)}
      </p>
      <ul className="pills" aria-label="Totals">
        <li>Visitors: {number(overview.visitors)}</li>
        <li>Visits: {number(overview.visits)}</li>
        <li>Pageviews: {number(overview.pageviews)}</li>
        <li>Bounce rate: {overview.bounce_rate === null ? "–" : `${overview.bounce_rate}%`}</li>
        <li>Visit duration: {overview.visit_duration === null ? "–" : `${overview.visit_duration} s`}</li>
      </ul>
      {overview.breakdowns.map((breakdown) => (
        <table key={breakdown.dimension}>
          <caption>Top {humanize(breakdown.dimension)}</caption>
          <thead>
            <tr>
              <th scope="col">{humanize(breakdown.dimension)}</th>
              <th scope="col">Visitors</th>
              <th scope="col">Pageviews</th>
            </tr>
          </thead>
          <tbody>
            {breakdown.rows.length === 0 ? (
              <tr>
                <td colSpan={3} className="muted">No data.</td>
              </tr>
            ) : breakdown.rows.map((row) => (
              <tr key={row.value}>
                <td>{row.value || "(none)"}</td>
                <td>{number(row.visitors)}</td>
                <td>{number(row.pageviews)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ))}
    </>
  );
}
