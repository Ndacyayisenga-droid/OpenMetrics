import Link from "next/link";
import { formatDate } from "@/lib/format";
import type { OrganizationSummary } from "@/lib/types";

/** The organizations a search found. */
export function SearchResults({ query, results }: { query: string; results: OrganizationSummary[] }) {
  if (results.length === 0) return <p className="muted">No organization matches “{query}”.</p>;
  return (
    <table>
      <caption className="sr-only">Organizations matching “{query}”</caption>
      <thead>
        <tr>
          <th scope="col">Organization</th>
          <th scope="col">Plan</th>
          <th scope="col">Members</th>
          <th scope="col">Sites</th>
          <th scope="col">Open flags</th>
          <th scope="col">Created</th>
        </tr>
      </thead>
      <tbody>
        {results.map((organization) => (
          <tr key={organization.id}>
            <td>
              <Link href={`/organizations/${organization.id}`}>{organization.name}</Link>
              <div className="mono muted">{organization.id}</div>
            </td>
            <td>{organization.plan.name}</td>
            <td>{organization.members}</td>
            <td>{organization.sites}</td>
            <td>{organization.open_abuse_flags > 0 ? <strong>{organization.open_abuse_flags}</strong> : 0}</td>
            <td>{formatDate(organization.created_at)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
