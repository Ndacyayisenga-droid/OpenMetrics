/**
 * The cookie that keeps the organization a user chose in the switcher (its ID), for every page, the site picker and
 * the server's calls. The backend checks membership on every request, so a stale or forged value only falls back to
 * the user's first organization.
 */
export const ORGANIZATION_COOKIE = "om_organization";

/** How long the choice is kept: a year. */
export const ORGANIZATION_COOKIE_MAX_AGE = 365 * 24 * 60 * 60;

/** The cookie's settings: readable by the server only, sent with this site's requests. */
export const organizationCookieOptions = () => ({
  path: "/",
  httpOnly: true,
  sameSite: "lax" as const,
  secure: process.env.NODE_ENV === "production",
  maxAge: ORGANIZATION_COOKIE_MAX_AGE,
});
