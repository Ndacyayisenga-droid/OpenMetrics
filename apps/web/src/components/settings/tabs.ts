/**
 * The tabs of the Settings page, in order; `?tab=` opens one of them. A plain module, so the server page can read the
 * list (a value exported from a client component is only a reference on the server).
 */
export const SETTINGS_TABS = ["general", "privacy", "data", "audit", "sharing", "team", "integrations", "notifications"] as const;

export type SettingsTab = (typeof SETTINGS_TABS)[number];

/** The tab named in the URL, or undefined for none or an unknown one. */
export function settingsTab(value: unknown): SettingsTab | undefined {
  return SETTINGS_TABS.find((tab) => tab === value);
}
