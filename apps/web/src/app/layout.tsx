import type { Metadata } from "next";
import { Geist, Geist_Mono } from "next/font/google";
import { EventsProvider } from "@/components/common/EventsProvider";
import { SitesProvider } from "@/components/common/SitesProvider";
import { Sidebar } from "@/components/layout/Sidebar";
import { TopBar } from "@/components/layout/TopBar";
import { getCurrentUser } from "@/lib/data/me";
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

export default async function RootLayout({ children }: LayoutProps<"/">) {
  const [user, websites] = await Promise.all([getCurrentUser(), getWebsites()]);

  return (
    <html lang="en" className={`${geistSans.variable} ${geistMono.variable} h-full antialiased`}>
      <body className="flex min-h-full bg-background fit:h-dvh fit:overflow-hidden">
        <SitesProvider initialSites={websites}>
          <EventsProvider>
            <Sidebar />
            <div className="flex min-w-0 flex-1 flex-col">
              <TopBar user={user} />
              <main className="flex-1 fit:min-h-0 fit:overflow-y-auto">{children}</main>
            </div>
          </EventsProvider>
        </SitesProvider>
      </body>
    </html>
  );
}
