import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { describeRule, NotificationSettings } from "@/components/settings/notifications/NotificationSettings";
import type { NotificationPreferences, SiteAlerts } from "@/lib/data/notifications";

const actions = vi.hoisted(() => ({ saveNotificationSetting: vi.fn(), createAlertRule: vi.fn(), deleteAlertRule: vi.fn() }));
vi.mock("@/lib/data/notification-actions", () => actions);

const KINDS: [Schemas["NotificationKind"], boolean][] = [
  ["usage_soft", false],
  ["usage_grace", false],
  ["usage_hard", true],
  ["billing_trial_ending", true],
  ["billing_early_access_ending", true],
  ["billing_payment_failed", true],
  ["billing_ended", true],
  ["team_invited", false],
  ["team_role_changed", false],
  ["alert_traffic", false],
  ["alert_goal", false],
];
const SETTINGS: Schemas["NotificationSetting"][] = KINDS.map(([kind, required]) => ({
  kind,
  email: kind !== "team_invited",
  in_app: true,
  required,
}));

const DROP: Schemas["AlertRule"] = {
  id: "r-1",
  type: "traffic_drop",
  metric: "visitors",
  goal_id: null,
  threshold: 50,
  created_at: "2026-12-10T09:00:00Z",
};

const alerts = (overrides: Partial<SiteAlerts> = {}): SiteAlerts => ({
  siteId: "site-1",
  siteName: "Shop",
  rules: [DROP],
  goals: [{ id: "g-1", name: "Signup" }],
  canEdit: true,
  ...overrides,
});

const preferences = (overrides: Partial<NotificationPreferences> = {}): NotificationPreferences => ({
  settings: SETTINGS,
  alerts: alerts(),
  ...overrides,
});

describe("NotificationSettings", () => {
  beforeEach(() => {
    actions.saveNotificationSetting.mockReset();
    actions.createAlertRule.mockReset();
    actions.deleteAlertRule.mockReset().mockResolvedValue({ ok: true, value: undefined });
  });

  it("shows each kind's channels and locks the required ones", () => {
    render(<NotificationSettings preferences={preferences()} />);

    expect(screen.getByRole("switch", { name: "Email: Most of an event allowance used" })).toBeChecked();
    // Base UI marks a disabled switch with aria-disabled.
    const locked = (name: string) => screen.getByRole("switch", { name }).getAttribute("aria-disabled");
    expect(locked("Email: Most of an event allowance used")).not.toBe("true");
    expect(locked("Email: Events refused after the grace period")).toBe("true");
    expect(locked("In the app: A payment failed")).toBe("true");
    expect(locked("Email: Invited to an organization")).toBe("true");
    expect(screen.getByRole("switch", { name: "Email: Invited to an organization" })).not.toBeChecked();
    expect(screen.getAllByText("Required")).toHaveLength(5);
  });

  it("saves a channel at once", async () => {
    // GIVEN
    const user = userEvent.setup();
    const saved = SETTINGS.map((setting) => (setting.kind === "alert_traffic" ? { ...setting, email: false } : setting));
    actions.saveNotificationSetting.mockResolvedValue({ ok: true, value: saved });
    render(<NotificationSettings preferences={preferences()} />);
    const toggle = screen.getByRole("switch", { name: "Email: Traffic alerts" });

    // WHEN
    await user.click(toggle);

    // THEN
    await waitFor(() => expect(toggle).not.toBeChecked());
    expect(actions.saveNotificationSetting).toHaveBeenCalledWith(
      { kind: "alert_traffic", email: false, in_app: true },
      expect.any(String),
    );
  });

  it("explains a failed save and keeps the switch", async () => {
    const user = userEvent.setup();
    actions.saveNotificationSetting.mockResolvedValue({ ok: false, error: "notifications.saveFailed", keepKey: true });
    render(<NotificationSettings preferences={preferences()} />);
    const toggle = screen.getByRole("switch", { name: "In the app: Goal alerts" });

    await user.click(toggle);

    expect(await screen.findByRole("alert")).toHaveTextContent("The setting could not be saved");
    expect(toggle).toBeChecked();
  });

  it("lists the alerts as sentences and deletes one", async () => {
    // GIVEN
    const user = userEvent.setup();
    const goal: Schemas["AlertRule"] = { ...DROP, id: "r-2", type: "goal_below", metric: null, goal_id: "g-1", threshold: 5 };
    render(<NotificationSettings preferences={preferences({ alerts: alerts({ rules: [DROP, goal] }) })} />);
    const list = screen.getByRole("list", { name: "Alerts of Shop" });
    expect(within(list).getAllByRole("listitem").map((item) => item.textContent)).toEqual([
      "Visitors fall 50% or more below the daily average of the 7 days before",
      "Signup: fewer than 5 conversions in a day",
    ]);

    // WHEN
    await user.click(screen.getByRole("button", { name: /Delete the alert: Signup/ }));

    // THEN
    await waitFor(() => expect(within(list).getAllByRole("listitem")).toHaveLength(1));
    expect(actions.deleteAlertRule).toHaveBeenCalledWith("site-1", "r-2", expect.any(String));
  });

  it("adds a traffic alert", async () => {
    // GIVEN
    const user = userEvent.setup();
    const created: Schemas["AlertRule"] = { ...DROP, id: "r-3", threshold: 30 };
    actions.createAlertRule.mockResolvedValue({ ok: true, value: created });
    render(<NotificationSettings preferences={preferences({ alerts: alerts({ rules: [] }) })} />);
    expect(screen.getByText("No alerts yet.")).toBeInTheDocument();

    // WHEN
    const threshold = screen.getByRole("spinbutton", { name: "By at least (%)" });
    await user.clear(threshold);
    await user.type(threshold, "30");
    await user.click(screen.getByRole("button", { name: "Add alert" }));

    // THEN
    await waitFor(() =>
      expect(actions.createAlertRule).toHaveBeenCalledWith(
        "site-1",
        { type: "traffic_drop", metric: "visitors", threshold: 30 },
        expect.any(String),
      ),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Added: Visitors fall 30% or more");
    expect(screen.getByRole("list", { name: "Alerts of Shop" })).toBeInTheDocument();
  });

  it("checks the threshold before sending", async () => {
    const user = userEvent.setup();
    render(<NotificationSettings preferences={preferences()} />);
    const threshold = screen.getByRole("spinbutton", { name: "By at least (%)" });
    await user.clear(threshold);
    await user.type(threshold, "150");
    await user.click(screen.getByRole("button", { name: "Add alert" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("from 1 to 100");
    expect(threshold).toHaveAttribute("aria-invalid", "true");
    expect(actions.createAlertRule).not.toHaveBeenCalled();
  });

  it("shows viewers the alerts without changing them", () => {
    render(<NotificationSettings preferences={preferences({ alerts: alerts({ canEdit: false }) })} />);

    expect(screen.queryByRole("button", { name: /Delete the alert/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add alert" })).not.toBeInTheDocument();
    expect(screen.getByText("Owners, admins and editors add and delete alerts.")).toBeInTheDocument();
  });

  it("says what is missing without a website or settings", () => {
    render(<NotificationSettings preferences={{ settings: null }} />);

    expect(screen.getByText(/Your notification settings could not be loaded/)).toBeInTheDocument();
    expect(screen.getByText("Add a website to set up traffic and goal alerts.")).toBeInTheDocument();
  });

  it("names a goal that no longer exists", () => {
    const rule: Schemas["AlertRule"] = { ...DROP, type: "goal_below", metric: null, goal_id: "gone", threshold: 1 };
    expect(describeRule(rule, [])).toBe("a deleted goal: fewer than 1 conversions in a day");
  });
});
