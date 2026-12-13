import { cache } from "react";
import { toCurrentUser } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import type { CurrentUser } from "@/lib/data/types";

/** The signed-in user (`GET /api/v1/me`). Cached per request. */
export const getCurrentUser = cache(async (): Promise<CurrentUser> => {
  const source = await getDataSource();
  return toCurrentUser(await source.getMe());
});
