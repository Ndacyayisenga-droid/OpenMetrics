import { initLocale } from "@/lib/i18n/request-locale";
/** Pages for signed-out users: no dashboard chrome, the content centred. */
export default async function AuthLayout({ children }: LayoutProps<"/[lang]">) {
  await initLocale();
  return <main className="flex flex-1 items-center justify-center px-4 py-16">{children}</main>;
}
