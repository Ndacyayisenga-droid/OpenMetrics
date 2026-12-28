import type { Metadata } from "next";
import { Shell } from "@/components/Shell";
import { adminApi, describeProblem } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import type { AuditEntry } from "@/lib/types";

export const metadata: Metadata = { title: "Audit" };

/** The latest Admin API calls (role admin), newest first. */
export default async function AuditPage() {
  const result = await adminApi<{ data: AuditEntry[] }>("GET", "/internal/admin/v1/audit?limit=200");
  return (
    <Shell>
      {() => (
        <>
          <h1>Audit</h1>
          {!result.ok ? (
            <p role="alert" className="notice error">
              {describeProblem(result.problem)}
            </p>
          ) : result.data.data.length === 0 ? (
            <p className="muted">No calls yet.</p>
          ) : (
            <table>
              <caption className="sr-only">The latest 200 calls</caption>
              <thead>
                <tr>
                  <th scope="col">When</th>
                  <th scope="col">Staff</th>
                  <th scope="col">Action</th>
                  <th scope="col">Target</th>
                  <th scope="col">Reason</th>
                  <th scope="col">Status</th>
                </tr>
              </thead>
              <tbody>
                {result.data.data.map((entry) => (
                  <tr key={entry.id}>
                    <td>{formatDateTime(entry.at)}</td>
                    <td>{entry.staff_email ?? <span className="muted">no valid token</span>}</td>
                    <td>{entry.action ?? <span className="mono">{entry.method} {entry.path}</span>}</td>
                    <td className="mono">{entry.target_id ?? "–"}</td>
                    <td>{entry.reason ?? "–"}</td>
                    <td>{entry.status}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </>
      )}
    </Shell>
  );
}
