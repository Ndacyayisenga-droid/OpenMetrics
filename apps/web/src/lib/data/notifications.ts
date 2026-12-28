import "server-only";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";

/** What Settings → Notifications shows. */
export type NotificationPreferences = {
  /** The user's channels for every kind; `null` when they could not be loaded. */
  settings: Schemas["NotificationSetting"][] | null;
  /** The alert rules of the current website; undefined without a website. */
  alerts?: SiteAlerts;
};

/** The alert rules of a website, with its goals to name the goal rules and to choose from. */
export type SiteAlerts = {
  siteId: string;
  siteName: string;
  /** Its rules, oldest first; `null` when they could not be loaded. */
  rules: Schemas["AlertRule"][] | null;
  goals: Pick<Schemas["Goal"], "id" | "name">[];
  /** Owners, admins and editors add and delete rules (the API's `SiteAccess.editable`). */
  canEdit: boolean;
};

/**
 * The notification centre's first page: the 50 newest notifications and the unread count. `null` when they could not
 * be loaded, so the top bar still shows; the centre loads them again when opened.
 */
export async function getNotifications(): Promise<Schemas["NotificationList"] | null> {
  try {
    return await (await getDataSource()).listNotifications();
  } catch {
    return null;
  }
}

/** Settings → Notifications: the user's channels and the current website's alert rules. */
export async function getNotificationPreferences(
  site: Pick<Schemas["Site"], "id" | "name"> | undefined,
  canEdit: boolean,
): Promise<NotificationPreferences> {
  const source = await getDataSource();
  const [settings, rules, goals] = await Promise.all([
    source.getNotificationSettings().then((value) => value.settings, unavailable),
    site ? source.listAlertRules(site.id).catch(unavailable) : null,
    site ? source.listGoals(site.id).catch(() => []) : [],
  ]);
  return {
    settings,
    alerts: site && {
      siteId: site.id,
      siteName: site.name,
      rules,
      goals: goals.map((goal) => ({ id: goal.id, name: goal.name })),
      canEdit,
    },
  };
}

/** A server error leaves the part empty with a note; anything else, such as an expired session, fails the page. */
function unavailable(error: unknown): null {
  if (error instanceof ApiError && error.status >= 500) return null;
  throw error;
}
