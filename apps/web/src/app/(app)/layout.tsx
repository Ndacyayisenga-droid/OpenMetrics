import { Suspense } from "react";
import { EventsProvider } from "@/components/common/EventsProvider";
import { SitesProvider } from "@/components/common/SitesProvider";
import { Sidebar } from "@/components/layout/Sidebar";
import { TopBarFallback, TopBarLoader } from "@/components/layout/TopBarLoader";
import { getWebsites } from "@/lib/data/sites";

/** The dashboard: sidebar, top bar and the selected site. Only signed-in users get here (src/proxy.ts). */
export default function AppLayout({ children }: LayoutProps<"/">) {
  // Not awaited: the shell renders at once, and components that need the sites suspend.
  const websites = getWebsites();

  return (
    <SitesProvider sitesPromise={websites}>
      <EventsProvider>
        <Sidebar />
        <div className="flex min-w-0 flex-1 flex-col">
          <Suspense fallback={<TopBarFallback />}>
            <TopBarLoader />
          </Suspense>
          <main className="flex-1 fit:min-h-0 fit:overflow-y-auto">{children}</main>
        </div>
      </EventsProvider>
    </SitesProvider>
  );
}
