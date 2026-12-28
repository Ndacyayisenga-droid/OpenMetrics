import { PageSkeleton } from "@/components/common/PageSkeleton";
import { initLocale } from "@/lib/i18n/request-locale";

export default async function Loading() {
  await initLocale();
  return <PageSkeleton layout="dashboard" stats={6} />;
}
