/** The page an invitation email links to, with the token in the fragment: `/invitations/accept#token=…`. */
export const INVITATION_PAGE = "/invitations/accept";

/** Where the token waits while its owner signs in: this tab's session storage, gone when the tab closes. */
const STORAGE_KEY = "om.invitation";

/** The token of a `#token=…` fragment, or an empty string. */
export function tokenOf(hash: string): string {
  return new URLSearchParams(hash.replace(/^#/, "")).get("token") ?? "";
}

/**
 * Takes an invitation token out of the address bar (the fragment, which no server or Referer header sees) into this
 * tab's session storage, so it survives the way through sign-in. Returns the token, or an empty string for none.
 */
export function keepInvitationToken(): string {
  const token = tokenOf(window.location.hash);
  if (window.location.hash) {
    window.history.replaceState(null, "", window.location.pathname + window.location.search);
  }
  if (token) sessionStorage.setItem(STORAGE_KEY, token);
  return token;
}

/** The token kept by {@link keepInvitationToken}, or an empty string. */
export function keptInvitationToken(): string {
  return sessionStorage.getItem(STORAGE_KEY) ?? "";
}

/** Forgets the kept token, once the invitation is accepted or cannot be used. */
export function forgetInvitationToken(): void {
  sessionStorage.removeItem(STORAGE_KEY);
}
