/** The signed-in staff member, as the Admin API sees them. Server only; cached per request. */
import "server-only";
import { cache } from "react";
import { adminApi, type ApiResult } from "@/lib/api";
import type { StaffMember } from "@/lib/types";

export const getStaff = cache(async (): Promise<ApiResult<StaffMember>> =>
  adminApi<StaffMember>("GET", "/internal/admin/v1/me"));

/** Whether the staff member may do what the `admin` role allows. */
export function isAdmin(staff: StaffMember): boolean {
  return staff.roles.includes("admin");
}
