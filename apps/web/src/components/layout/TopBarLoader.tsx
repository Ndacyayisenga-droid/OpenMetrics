import { TopBar } from "@/components/layout/TopBar";
import { getSessionUser } from "@/lib/auth/session";

/** Loads the signed-in user from the session on the server for the top bar. Render inside <Suspense>. */
export async function TopBarLoader() {
  const user = await getSessionUser();
  return <TopBar user={user} />;
}

/** Shown while the top bar loads: an empty bar of the same height, so the page does not jump. */
export function TopBarFallback() {
  return (
    <div className="flex items-center border-b border-border/70 px-4 py-4 sm:px-6 lg:px-10 compact:py-3" aria-hidden>
      <div className="h-9" />
    </div>
  );
}
