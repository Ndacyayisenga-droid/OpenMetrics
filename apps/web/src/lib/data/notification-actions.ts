"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions of the notification centre (top bar) and of Settings → Notifications: reading notifications, the
// channels per kind and a website's alert rules.

export type NotificationResult<T = undefined> = { ok: true; value: T } | { ok: false; error: MessageKey; keepKey: boolean };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** The newest notifications again, for the centre's refresh; `null` when they could not be loaded. */
export async function refreshNotifications(): Promise<Schemas["NotificationList"] | null> {
  try {
    return await (await getDataSource()).listNotifications();
  } catch (error) {
    unstable_rethrow(error);
    return null;
  }
}

/** Marks notifications read: the listed ones, or every one with `"all"`. */
export async function markNotificationsRead(ids: readonly string[] | "all", idempotencyKey: string): Promise<NotificationResult> {
  if (ids !== "all" && (ids.length === 0 || ids.length > 50 || !ids.every((id) => UUID.test(id)))) {
    return { ok: false, error: "notifications.readFailed", keepKey: false };
  }
  try {
    await (await getDataSource()).markNotificationsRead(ids === "all" ? { all: true } : { ids: [...ids] }, idempotencyKey);
    return { ok: true, value: undefined };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "notifications.readFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Sets the channels of one kind; returns every kind's channels. */
export async function saveNotificationSetting(
  setting: Schemas["NotificationSettingsUpdate"]["settings"][number],
  idempotencyKey: string,
): Promise<NotificationResult<Schemas["NotificationSetting"][]>> {
  try {
    const saved = await (await getDataSource()).updateNotificationSettings({ settings: [setting] }, idempotencyKey);
    return { ok: true, value: saved.settings };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "notifications.saveFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Adds an alert rule to a website. */
export async function createAlertRule(
  siteId: string,
  rule: Schemas["AlertRuleInput"],
  idempotencyKey: string,
): Promise<NotificationResult<Schemas["AlertRule"]>> {
  if (!UUID.test(siteId)) return { ok: false, error: "alerts.addFailed", keepKey: false };
  try {
    const created = await (await getDataSource()).createAlertRule(siteId, rule, idempotencyKey);
    revalidatePath("/settings");
    return { ok: true, value: created };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.code === "conflict") return { ok: false, error: "alerts.limit", keepKey: false };
    if (error instanceof ApiError && error.code === "forbidden") return { ok: false, error: "alerts.forbidden", keepKey: false };
    if (error instanceof ApiError && error.code === "validation_failed") {
      return { ok: false, error: "alerts.invalid", keepKey: false };
    }
    return { ok: false, error: "alerts.addFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Deletes an alert rule; one deleted already counts as deleted. */
export async function deleteAlertRule(siteId: string, ruleId: string, idempotencyKey: string): Promise<NotificationResult> {
  if (!UUID.test(siteId) || !UUID.test(ruleId)) return { ok: false, error: "alerts.deleteFailed", keepKey: false };
  try {
    await (await getDataSource()).deleteAlertRule(siteId, ruleId, idempotencyKey);
  } catch (error) {
    unstable_rethrow(error);
    if (!(error instanceof ApiError && error.code === "not_found")) {
      return { ok: false, error: "alerts.deleteFailed", keepKey: keepsIdempotencyKey(error) };
    }
  }
  revalidatePath("/settings");
  return { ok: true, value: undefined };
}
