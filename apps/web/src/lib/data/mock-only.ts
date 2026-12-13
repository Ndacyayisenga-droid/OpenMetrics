/**
 * Data that the contract does not cover yet, used by Phase 1 pages until the feature exists.
 * Each export names the phase and issue that replaces it. Safe to import from client components.
 */
import { billing, billingFeatures, integrations, notificationSettings, retentionOptions, teamMembers } from "@/lib/app-data";
import type { RecentEvent } from "@/lib/data/types";

/** TODO(P3, Event Explorer feed): the dashboard's latest events. */
export const recentEvents: RecentEvent[] = [
  { id: "e1", name: "signup", kind: "conversion", minutesAgo: 2 },
  { id: "e2", name: "page_view", kind: "pageview", minutesAgo: 3 },
  { id: "e3", name: "custom_event", kind: "custom", minutesAgo: 5 },
  { id: "e4", name: "purchase", kind: "conversion", minutesAgo: 7 },
  { id: "e5", name: "page_view", kind: "pageview", minutesAgo: 8 },
];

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
