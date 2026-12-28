import { cache } from "react";
import { toAccountProfile, toCurrentUser, toLegal } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import type { AccountProfile, CurrentUser, Legal } from "@/lib/data/types";
import { websiteUrl } from "@/lib/website";

/** `GET /api/v1/me`, once per request for every function below. */
const getMe = cache(async () => (await getDataSource()).getMe());

/** The signed-in user (`GET /api/v1/me`). Cached per request. */
export const getCurrentUser = cache(async (): Promise<CurrentUser> => toCurrentUser(await getMe()));

/** The signed-in user with the link to the identity provider's account page, for Settings. Cached per request. */
export const getAccountProfile = cache(async (): Promise<AccountProfile> => toAccountProfile(await getMe()));

/** The terms of service the user must accept, and the legal pages on the website. Cached per request. */
export const getLegal = cache(async (): Promise<Legal> => toLegal(await getMe(), websiteUrl()));
