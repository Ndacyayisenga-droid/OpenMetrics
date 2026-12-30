/**
 * The profile picture to show for the signed-in user: the ID token's `picture`, but only when the identity provider
 * itself serves it (same origin as the issuer, so HTTPS wherever the provider uses it). Pictures elsewhere (a social login's, say) are left out: the Content Security Policy
 * lets images come only from this site and the provider, so they could not load anyway.
 *
 * @param picture the `picture` claim of the session
 * @param issuer the identity provider's issuer URL
 * @returns the picture's URL, or undefined to show the initial
 */
export function providerPicture(picture: string | null | undefined, issuer: string | undefined): string | undefined {
  if (!picture || !issuer) return undefined;
  try {
    const url = new URL(picture);
    return url.origin === new URL(issuer).origin ? url.href : undefined;
  } catch {
    return undefined;
  }
}
