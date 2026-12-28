"use client";

import { useEffect } from "react";
import { keepInvitationToken } from "@/lib/invitation-token";

/**
 * On the sign-in page when it was reached from an invitation link: the browser carries the link's `#token=…` fragment
 * along the redirect to `/login`, and this keeps it for the invitation page, to which sign-in returns without it.
 */
export function KeepInvitationToken() {
  useEffect(() => {
    keepInvitationToken();
  }, []);
  return null;
}
