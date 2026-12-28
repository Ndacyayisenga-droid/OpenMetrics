import type { Schemas } from "@openmetrics/api-client";

/** The user's organizations to offer instead: those that do not require two-factor authentication. */
export function organizationsToOffer(organizations: readonly Schemas["Organization"][]): { id: string; name: string }[] {
  return organizations.filter((organization) => !organization.require_mfa).map(({ id, name }) => ({ id, name }));
}
