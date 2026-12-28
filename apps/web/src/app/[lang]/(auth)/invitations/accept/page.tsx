import type { Metadata } from "next";
import { InvitationAccept } from "@/components/invitations/InvitationAccept";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("invitation.title"), referrer: "no-referrer" };
}

/**
 * The link in an invitation email (`/invitations/accept#token=…`). It needs a signed-in user: src/proxy.ts sends
 * anyone else to sign in (or sign up) first, and the sign-in page keeps the token for the way back.
 */
export default async function AcceptInvitationPage() {
  await initLocale();
  return <InvitationAccept />;
}
