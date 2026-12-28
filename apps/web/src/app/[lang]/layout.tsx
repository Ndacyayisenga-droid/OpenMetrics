import type { Metadata } from "next";
import { Geist, Geist_Mono } from "next/font/google";
import { NuqsAdapter } from "nuqs/adapters/next/app";
import { LocaleProvider } from "@/lib/i18n/locale-context";
import { LOCALES } from "@/lib/i18n/locales";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import "../globals.css";

const geistSans = Geist({
  variable: "--font-geist-sans",
  subsets: ["latin"],
});

const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return {
    title: { default: t("app.name"), template: `%s · ${t("app.name")}` },
    description: t("app.description"),
  };
}

/** Every page is prerendered in each language: the proxy adds the language to the path (src/proxy.ts). */
export function generateStaticParams() {
  return LOCALES.map((lang) => ({ lang }));
}

/**
 * The document shell, in the request's language (src/lib/i18n). The dashboard chrome is in (app)/layout.tsx, the
 * sign-in page in (auth).
 */
export default async function RootLayout({ children }: LayoutProps<"/[lang]">) {
  const locale = await initLocale();
  return (
    <html lang={locale} className={`${geistSans.variable} ${geistMono.variable} h-full antialiased`}>
      <body className="flex min-h-full bg-background fit:h-dvh fit:overflow-hidden">
        <LocaleProvider locale={locale}>
          <NuqsAdapter>{children}</NuqsAdapter>
        </LocaleProvider>
      </body>
    </html>
  );
}
