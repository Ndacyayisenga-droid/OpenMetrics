import type { Metadata } from "next";
import { InvitationAccept } from "@/components/invitations/InvitationAccept";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("invitation.title"), referrer: "no-referrer" };

/**
 * The link in an invitation email (`/invitations/accept#token=…`). It needs a signed-in user: src/proxy.ts sends
 * anyone else to sign in (or sign up) first, and the sign-in page keeps the token for the way back.
 */
export default function AcceptInvitationPage() {
  return <InvitationAccept />;
}
