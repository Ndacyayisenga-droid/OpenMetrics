/**
 * Data that the contract does not cover yet, used by Phase 1 pages until the feature exists.
 * Each export names the phase and issue that replaces it. Safe to import from client components.
 */
import { integrations, notificationSettings, teamMembers } from "@/lib/app-data";

/**
 * TODO(P4, #342): choosing the retention period and the other privacy settings on Settings → Privacy.
 * TODO(P5, teams and notifications) and TODO(P8, integrations): the other Settings tabs.
 */
export const settingsMocks = { teamMembers, integrations, notificationSettings };
