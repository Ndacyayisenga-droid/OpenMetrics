import { NotFoundContent } from "@/app/[lang]/not-found";
import { initLocale } from "@/lib/i18n/request-locale";

export { generateMetadata } from "@/app/[lang]/not-found";

/** 404 for `notFound()` in a dashboard page: inside the dashboard layout, which has the `<main>`. */
export default async function AppNotFound() {
  await initLocale();
  return <NotFoundContent />;
}
