import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import {
  createAlertRule,
  deleteAlertRule,
  markNotificationsRead,
  refreshNotifications,
  saveNotificationSetting,
} from "@/lib/data/notification-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("server-only", () => ({}));

const SITE = "0193b9f0-1c2d-7e3f-8a4b-5c6d7e8f9a0b";
const RULE = "0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6d";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

type Sent = { method: string; url: string; body: unknown; key: string | null };

function recording(respond: () => Response): Sent[] {
  const sent: Sent[] = [];
  const record = async ({ request }: { request: Request }) => {
    const text = await request.text();
    sent.push({
      method: request.method,
      url: new URL(request.url).pathname,
      body: text ? JSON.parse(text) : null,
      key: request.headers.get("Idempotency-Key"),
    });
    return respond();
  };
  server.use(
    http.post("*/api/v1/me/notifications/read", record),
    http.put("*/api/v1/me/notification-settings", record),
    http.post("*/api/v1/sites/:site_id/alert-rules", record),
    http.delete("*/api/v1/sites/:site_id/alert-rules/:alert_rule_id", record),
  );
  return sent;
}

describe("Notification actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("loads the notification centre, and null when the backend fails", async () => {
    expect((await refreshNotifications())?.unread_count).toBe(1);
    server.use(http.get("*/api/v1/me/notifications", () => problem(503, "service_unavailable")));
    expect(await refreshNotifications()).toBeNull();
  });

  it("marks listed or all notifications read with the Idempotency-Key", async () => {
    // GIVEN
    const sent = recording(() => new HttpResponse(null, { status: 204 }));

    // WHEN
    const listed = await markNotificationsRead([RULE], "key-1");
    const all = await markNotificationsRead("all", "key-2");

    // THEN
    expect(listed).toEqual({ ok: true, value: undefined });
    expect(all).toEqual({ ok: true, value: undefined });
    expect(sent).toEqual([
      { method: "POST", url: "/api/v1/me/notifications/read", body: { ids: [RULE] }, key: "key-1" },
      { method: "POST", url: "/api/v1/me/notifications/read", body: { all: true }, key: "key-2" },
    ]);
  });

  it("refuses ids that are not notification ids without calling the backend", async () => {
    const sent = recording(() => new HttpResponse(null, { status: 204 }));
    expect(await markNotificationsRead([], "key")).toEqual({ ok: false, error: "notifications.readFailed", keepKey: false });
    expect(await markNotificationsRead(["../me"], "key")).toEqual({ ok: false, error: "notifications.readFailed", keepKey: false });
    expect(sent).toEqual([]);
  });

  it("saves one kind's channels and returns every kind's", async () => {
    // GIVEN
    const settings = [{ kind: "alert_goal", email: false, in_app: true, required: false }];
    const sent = recording(() => HttpResponse.json({ settings }));

    // WHEN
    const result = await saveNotificationSetting({ kind: "alert_goal", email: false, in_app: true }, "key-3");

    // THEN
    expect(result).toEqual({ ok: true, value: settings });
    expect(sent[0]).toEqual({
      method: "PUT",
      url: "/api/v1/me/notification-settings",
      body: { settings: [{ kind: "alert_goal", email: false, in_app: true }] },
      key: "key-3",
    });
  });

  it("keeps the key after a server error and drops it after a refusal", async () => {
    recording(() => problem(503, "service_unavailable"));
    expect(await saveNotificationSetting({ kind: "usage_soft", email: false, in_app: true }, "k")).toEqual({
      ok: false,
      error: "notifications.saveFailed",
      keepKey: true,
    });
    server.resetHandlers();
    recording(() => problem(422, "validation_failed"));
    expect(await saveNotificationSetting({ kind: "usage_hard", email: false, in_app: true }, "k")).toEqual({
      ok: false,
      error: "notifications.saveFailed",
      keepKey: false,
    });
  });

  it("adds an alert rule and refreshes Settings", async () => {
    // GIVEN
    const rule = { id: RULE, type: "traffic_drop", metric: "visitors", goal_id: null, threshold: 50, created_at: "2026-12-10T09:00:00Z" };
    const sent = recording(() => HttpResponse.json(rule, { status: 201 }));

    // WHEN
    const result = await createAlertRule(SITE, { type: "traffic_drop", metric: "visitors", threshold: 50 }, "key-4");

    // THEN
    expect(result).toEqual({ ok: true, value: rule });
    expect(sent[0]).toMatchObject({ method: "POST", url: `/api/v1/sites/${SITE}/alert-rules`, key: "key-4" });
    expect(revalidatePath).toHaveBeenCalledWith("/settings");
  });

  it.each([
    [409, "conflict", "alerts.limit"],
    [403, "forbidden", "alerts.forbidden"],
    [422, "validation_failed", "alerts.invalid"],
    [500, "internal_error", "alerts.addFailed"],
  ])("explains a %i %s when adding a rule", async (status, code, error) => {
    recording(() => problem(status, code));
    const result = await createAlertRule(SITE, { type: "goal_below", goal_id: RULE, threshold: 5 }, "k");
    expect(result).toMatchObject({ ok: false, error });
  });

  it("deletes a rule, also one that is gone already", async () => {
    // GIVEN
    const sent = recording(() => new HttpResponse(null, { status: 204 }));

    // WHEN
    const deleted = await deleteAlertRule(SITE, RULE, "key-5");
    server.resetHandlers();
    recording(() => problem(404, "not_found"));
    const gone = await deleteAlertRule(SITE, RULE, "key-6");

    // THEN
    expect(deleted).toEqual({ ok: true, value: undefined });
    expect(gone).toEqual({ ok: true, value: undefined });
    expect(sent[0]).toMatchObject({ method: "DELETE", url: `/api/v1/sites/${SITE}/alert-rules/${RULE}`, key: "key-5" });
    expect(await deleteAlertRule("not-a-site", RULE, "k")).toMatchObject({ ok: false, error: "alerts.deleteFailed" });
  });
});
