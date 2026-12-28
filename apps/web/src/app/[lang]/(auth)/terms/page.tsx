import type { Metadata } from "next";
import { connection } from "next/server";
import { Suspense } from "react";
import { TermsAcceptance } from "@/components/terms/TermsAcceptance";
import { getLegal } from "@/lib/data/me";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("terms.title") };
}

/**
 * Where a user lands who has not accepted the current terms of service (src/lib/api/backend.ts sends every
 * `403 terms_not_accepted` here): after sign-up, and when the terms change. It reads only the profile, which the
 * backend answers before the terms are accepted.
 */
export default async function TermsPage() {
  await initLocale();
  return (
    <Suspense fallback={<div className="h-80 w-full max-w-md rounded-xl border border-border" aria-hidden />}>
      <TermsContent />
    </Suspense>
  );
}

/** Reads the signed-in user's data, so it renders per request inside the page's Suspense boundary. */
async function TermsContent() {
  await connection();
  return <TermsAcceptance legal={await getLegal()} />;
}
