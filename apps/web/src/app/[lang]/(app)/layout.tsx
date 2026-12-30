import { Suspense } from "react";
import { BrowserErrorReporter } from "@/components/common/BrowserErrorReporter";
import {
  PageMain,
  PageTransitionProvider,
} from "@/components/layout/PageTransition";
import { QuotaBanner } from "@/components/layout/QuotaBanner";
import { Sidebar } from "@/components/layout/Sidebar";
import { SkipLink } from "@/components/layout/SkipLink";
import { TopBarFallback, TopBarLoader } from "@/components/layout/TopBarLoader";
import { errorTrackingEnabled } from "@/lib/error-tracking";
import { initLocale } from "@/lib/i18n/request-locale";

/**
 * The dashboard: sidebar, top bar, the quota banner when the organization nears or passes its plan's allowance,
 * and the page, and, while error tracking is configured, the reporter of browser errors. Only signed-in users get here (src/proxy.ts). The selected
 * site is the `site` URL parameter (src/lib/search-params.ts), which pages and the top bar read themselves.
 */
export default async function AppLayout({ children }: LayoutProps<"/[lang]">) {
  await initLocale();
  return (
    <PageTransitionProvider>
      {errorTrackingEnabled() ? <BrowserErrorReporter /> : null}
      <SkipLink />
      <Sidebar />
      <div className="flex min-w-0 flex-1 flex-col">
        <Suspense fallback={<TopBarFallback />}>
          <TopBarLoader />
        </Suspense>
        <Suspense fallback={null}>
          <QuotaBanner />
        </Suspense>
        <PageMain className="flex-1 fit:min-h-0 fit:overflow-y-auto">
          {children}
        </PageMain>
      </div>
    </PageTransitionProvider>
  );
}
