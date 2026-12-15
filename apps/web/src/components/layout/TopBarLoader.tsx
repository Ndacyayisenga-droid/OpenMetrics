import { TopBar } from "@/components/layout/TopBar";
import { getSessionUser } from "@/lib/auth/session";
import { toSiteOption } from "@/lib/data/mappers";
import { getSites } from "@/lib/data/sites";

/** Loads the signed-in user and the organization's sites on the server for the top bar. Render inside <Suspense>. */
export async function TopBarLoader() {
  const [user, sites] = await Promise.all([getSessionUser(), getSites()]);
  return <TopBar user={user} sites={sites.map(toSiteOption)} />;
}

/** Shown while the top bar loads: an empty bar of the same height, so the page does not jump. */
export function TopBarFallback() {
  return (
    <div className="flex items-center border-b border-border/70 px-4 py-4 sm:px-6 lg:px-10 compact:py-3" aria-hidden>
      <div className="h-9" />
    </div>
  );
}
