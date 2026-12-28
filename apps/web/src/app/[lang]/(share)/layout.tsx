import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

/** Shared dashboards for people without an account: no navigation, only the product's name. */
export default async function ShareLayout({ children }: LayoutProps<"/[lang]">) {
  await initLocale();
  return (
    <div className="flex min-h-svh flex-col">
      <header className="border-b border-border px-4 py-3 sm:px-8">
        <p className="text-sm font-medium text-violet-600">{t("app.name")}</p>
      </header>
      <main id="main" className="mx-auto w-full max-w-7xl flex-1 px-4 py-8 sm:px-8">
        {children}
      </main>
    </div>
  );
}
