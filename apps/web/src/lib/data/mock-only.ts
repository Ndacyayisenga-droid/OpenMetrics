/**
 * Data that the contract does not cover yet, used by Phase 1 pages until the feature exists.
 * Each export names the phase and issue that replaces it. Safe to import from client components.
 */
import { billing, billingFeatures, integrations, notificationSettings, retentionOptions, teamMembers } from "@/lib/app-data";

/** TODO(P5, plans and subscriptions): the trial shown in the sidebar. */
export const trialPlan = { daysLeft: 12 };

/** TODO(P5, plans and subscriptions): plan, price, limits and features on Billing & Usage. */
export const billingPlan = {
  plan: billing.plan,
  price: billing.price,
  renewsOn: billing.renewsOn,
  eventLimit: billing.events.limit,
  websites: billing.websites,
  features: billingFeatures,
};

/**
 * TODO(P4, per-site retention): retention choices on Settings → Privacy (Phase 1 has one fixed period).
 * TODO(P5, teams and notifications) and TODO(P8, integrations): the other Settings tabs.
 */
export const settingsMocks = { retentionOptions, teamMembers, integrations, notificationSettings };
