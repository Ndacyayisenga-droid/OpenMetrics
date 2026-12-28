import type { Metadata } from "next";
import { Shell } from "@/components/Shell";
import { SearchResults } from "@/components/SearchResults";
import { adminApi, describeProblem } from "@/lib/api";
import type { OrganizationSummary } from "@/lib/types";

export const metadata: Metadata = { title: "Organizations" };

export default async function SearchPage({ searchParams }: { searchParams: Promise<{ q?: string | string[] }> }) {
  const raw = (await searchParams).q;
  const query = (Array.isArray(raw) ? raw[0] : raw ?? "").trim().slice(0, 320);
  const result = query.length >= 2
    ? await adminApi<{ data: OrganizationSummary[] }>("GET",
      `/internal/admin/v1/organizations?q=${encodeURIComponent(query)}`)
    : null;
  return (
    <Shell>
      {() => (
        <>
          <h1>Organizations</h1>
          <form role="search" className="search" action="/">
            <label htmlFor="q">Organization ID, member email, hostname or name</label>
            <div className="row">
              <input id="q" name="q" type="search" defaultValue={query} minLength={2} maxLength={320} required />
              <button type="submit" className="primary">
                Find
              </button>
            </div>
          </form>
          {result === null ? (
            <p className="muted">Account metadata only: analytics data needs the customer&apos;s consent.</p>
          ) : result.ok ? (
            <SearchResults query={query} results={result.data.data} />
          ) : (
            <p role="alert" className="notice error">
              {describeProblem(result.problem)}
            </p>
          )}
        </>
      )}
    </Shell>
  );
}
