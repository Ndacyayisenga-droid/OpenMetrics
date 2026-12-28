import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NotificationCentre, REFRESH_MS } from "@/components/layout/NotificationCentre";

const actions = vi.hoisted(() => ({ markNotificationsRead: vi.fn(), refreshNotifications: vi.fn() }));
vi.mock("@/lib/data/notification-actions", () => actions);
const organizations = vi.hoisted(() => ({ selectOrganization: vi.fn() }));
vi.mock("@/lib/data/organization-actions", () => organizations);
const router = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const notification = (id: string, overrides: Partial<Schemas["Notification"]> = {}): Schemas["Notification"] => ({
  id,
  kind: "alert_traffic",
  organization_id: "org-1",
  title: `Title ${id}`,
  body: `Body ${id}`,
  link: "/?site=site-1",
  created_at: "2026-12-20T05:10:00Z",
  read_at: null,
  ...overrides,
});

const LIST: Schemas["NotificationList"] = {
  data: [notification("n-1"), notification("n-2", { read_at: "2026-12-21T08:00:00Z", link: null })],
  unread_count: 1,
};

describe("NotificationCentre", () => {
  beforeEach(() => {
    actions.markNotificationsRead.mockReset().mockResolvedValue({ ok: true, value: undefined });
    actions.refreshNotifications.mockReset().mockResolvedValue(LIST);
    organizations.selectOrganization.mockReset().mockResolvedValue({ ok: true, value: undefined });
    router.push.mockReset();
    router.refresh.mockReset();
  });

  afterEach(() => vi.useRealTimers());

  it("shows the unread count and the notifications, newest first", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<NotificationCentre initial={LIST} organizationId="org-1" />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Notifications, 1 unread" }));

    // THEN
    const list = await screen.findByRole("list", { name: "Notifications" });
    const items = within(list).getAllByRole("button");
    expect(items.map((item) => item.textContent)).toEqual([
      expect.stringContaining("Unread: Title n-1"),
      expect.not.stringContaining("Unread"),
    ]);
    expect(screen.getByRole("link", { name: "Notification settings" })).toHaveAttribute("href", "/settings?tab=notifications");
    expect(actions.refreshNotifications).toHaveBeenCalled();
  });

  it("marks a notification read and goes to its cause", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<NotificationCentre initial={LIST} organizationId="org-1" />);
    await user.click(screen.getByRole("button", { name: "Notifications, 1 unread" }));

    // WHEN
    await user.click(await screen.findByRole("button", { name: /Title n-1/ }));

    // THEN
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/?site=site-1"));
    expect(actions.markNotificationsRead).toHaveBeenCalledWith(["n-1"], expect.any(String));
    expect(organizations.selectOrganization).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "Notifications" })).toBeInTheDocument();
  });

  it("switches to the notification's organization first", async () => {
    // GIVEN
    const user = userEvent.setup();
    const other = { data: [notification("n-3", { organization_id: "org-2", link: "/billing" })], unread_count: 1 };
    actions.refreshNotifications.mockResolvedValue(other);
    render(<NotificationCentre initial={other} organizationId="org-1" />);
    await user.click(screen.getByRole("button", { name: "Notifications, 1 unread" }));

    // WHEN
    await user.click(await screen.findByRole("button", { name: /Title n-3/ }));

    // THEN
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/billing"));
    expect(organizations.selectOrganization).toHaveBeenCalledWith("org-2");
  });

  it("marks all read", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<NotificationCentre initial={LIST} organizationId="org-1" />);
    await user.click(screen.getByRole("button", { name: "Notifications, 1 unread" }));

    // WHEN
    await user.click(await screen.findByRole("button", { name: "Mark all as read" }));

    // THEN
    expect(actions.markNotificationsRead).toHaveBeenCalledWith("all", expect.any(String));
    await waitFor(() => expect(screen.getByRole("button", { name: "Mark all as read" })).toBeDisabled());
  });

  it("says when there are none and when they could not be loaded", async () => {
    const user = userEvent.setup();
    actions.refreshNotifications.mockResolvedValue(null);
    const { unmount } = render(<NotificationCentre initial={null} />);
    await user.click(screen.getByRole("button", { name: "Notifications" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Notifications could not be loaded");
    unmount();

    actions.refreshNotifications.mockResolvedValue({ data: [], unread_count: 0 });
    render(<NotificationCentre initial={{ data: [], unread_count: 0 }} />);
    await user.click(screen.getByRole("button", { name: "Notifications" }));
    expect(await screen.findByText(/No notifications yet/)).toBeInTheDocument();
  });

  it("refreshes every minute, so a new notification shows within one", async () => {
    // GIVEN
    vi.useFakeTimers();
    actions.refreshNotifications.mockResolvedValue({ data: [notification("n-9"), ...LIST.data], unread_count: 2 });
    render(<NotificationCentre initial={LIST} organizationId="org-1" />);
    expect(screen.getByRole("button", { name: "Notifications, 1 unread" })).toBeInTheDocument();

    // WHEN
    await act(async () => {
      await vi.advanceTimersByTimeAsync(REFRESH_MS);
    });

    // THEN
    expect(screen.getByRole("button", { name: "Notifications, 2 unread" })).toBeInTheDocument();
  });
});
