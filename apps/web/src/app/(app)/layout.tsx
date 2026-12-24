import { Suspense } from "react";
import { EventsProvider } from "@/components/common/EventsProvider";
import {
  PageMain,
  PageTransitionProvider,
} from "@/components/layout/PageTransition";
import { Sidebar } from "@/components/layout/Sidebar";
import { TopBarFallback, TopBarLoader } from "@/components/layout/TopBarLoader";
import { t } from "@/lib/messages";

/**
 * The dashboard: sidebar, top bar and the page. Only signed-in users get here (src/proxy.ts). The selected
 * site is the `site` URL parameter (src/lib/search-params.ts), which pages and the top bar read themselves.
 */
export default function AppLayout({ children }: LayoutProps<"/">) {
  return (
    <EventsProvider>
      <PageTransitionProvider>
        {/* The first Tab stop: past the sidebar's links and the top bar to the page (WCAG 2.4.1). */}
        <a
          href="#main"
          className="fixed top-3 left-3 z-50 -translate-y-24 rounded-lg bg-background px-4 py-2 text-sm font-medium shadow-md ring-2 ring-violet-600 outline-none focus:translate-y-0"
        >
          {t("nav.skipToMain")}
        </a>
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
