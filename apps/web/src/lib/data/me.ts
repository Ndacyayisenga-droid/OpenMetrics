import { cache } from "react";
import { toAccountProfile, toCurrentUser } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import type { AccountProfile, CurrentUser } from "@/lib/data/types";

/** The signed-in user (`GET /api/v1/me`). Cached per request. */
export const getCurrentUser = cache(async (): Promise<CurrentUser> => {
  const source = await getDataSource();
  return toCurrentUser(await source.getMe());
});

/** The signed-in user with the link to the identity provider's account page, for Settings. Cached per request. */
export const getAccountProfile = cache(async (): Promise<AccountProfile> => {
  const source = await getDataSource();
  return toAccountProfile(await source.getMe());
});
