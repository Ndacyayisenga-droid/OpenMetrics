import type { Metadata } from "next";
import { connection } from "next/server";
import { Suspense } from "react";
import { MfaRequired } from "@/components/mfa/MfaRequired";
import { initLocale } from "@/lib/i18n/request-locale";
import { organizationsToOffer } from "@/lib/mfa";
import { getAccountProfile } from "@/lib/data/me";
import { getCurrentOrganization, getOrganizations } from "@/lib/data/sites";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("mfaRequired.title") };
}

/**
 * Where a member of an organization that requires two-factor authentication lands while they have none
 * (src/lib/api/backend.ts sends every `403 mfa_required` here). It reads only what the backend answers without a
 * second factor: the profile and the organizations.
 */
export default async function MfaRequiredPage() {
  await initLocale();
  return (
    <Suspense fallback={<div className="h-80 w-full max-w-md rounded-xl border border-border" aria-hidden />}>
      <MfaRequiredContent />
    </Suspense>
  );
}

/** Reads the signed-in user's data, so it renders per request inside the page's Suspense boundary. */
async function MfaRequiredContent() {
  await connection();
  const [account, organizations, current] = await Promise.all([getAccountProfile(), getOrganizations(), getCurrentOrganization()]);
  return (
    <MfaRequired
      organizationName={current?.require_mfa ? current.name : undefined}
      accountManagementUrl={account.accountManagementUrl}
      others={organizationsToOffer(organizations)}
    />
  );
}
