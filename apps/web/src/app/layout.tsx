import type { Metadata } from "next";
import { Suspense } from "react";
import { Geist, Geist_Mono } from "next/font/google";
import { EventsProvider } from "@/components/common/EventsProvider";
import { SitesProvider } from "@/components/common/SitesProvider";
import { Sidebar } from "@/components/layout/Sidebar";
import { TopBarFallback, TopBarLoader } from "@/components/layout/TopBarLoader";
import { getWebsites } from "@/lib/data/sites";
import { t } from "@/lib/messages";
import "./globals.css";

const geistSans = Geist({
  variable: "--font-geist-sans",
  subsets: ["latin"],
});

const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: { default: t("app.name"), template: `%s · ${t("app.name")}` },
  description: "Privacy-friendly website analytics dashboard.",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  // Not awaited: the shell renders at once, and components that need the sites suspend.
  const websites = getWebsites();

  return (
    <html lang="en" className={`${geistSans.variable} ${geistMono.variable} h-full antialiased`}>
      <body className="flex min-h-full bg-background fit:h-dvh fit:overflow-hidden">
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
      </body>
    </html>
  );
}
