import { Suspense } from "react";
import { EventsProvider } from "@/components/common/EventsProvider";
import {
  PageMain,
  PageTransitionProvider,
} from "@/components/layout/PageTransition";
import { Sidebar } from "@/components/layout/Sidebar";
import { SkipLink } from "@/components/layout/SkipLink";
import { TopBarFallback, TopBarLoader } from "@/components/layout/TopBarLoader";

/**
 * The dashboard: sidebar, top bar and the page. Only signed-in users get here (src/proxy.ts). The selected
 * site is the `site` URL parameter (src/lib/search-params.ts), which pages and the top bar read themselves.
 */
export default function AppLayout({ children }: LayoutProps<"/">) {
  return (
    <EventsProvider>
      <PageTransitionProvider>
        <SkipLink />
        <Sidebar />
        <div className="flex min-w-0 flex-1 flex-col">
          <Suspense fallback={<TopBarFallback />}>
            <TopBarLoader />
          </Suspense>
          <PageMain className="flex-1 fit:min-h-0 fit:overflow-y-auto">
            {children}
          </PageMain>
        </div>
      </PageTransitionProvider>
    </EventsProvider>
  );
}
