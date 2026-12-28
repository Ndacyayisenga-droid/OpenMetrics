"use client";

import { useCallback, useEffect, useState, useTransition } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Bell } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { markNotificationsRead, refreshNotifications } from "@/lib/data/notification-actions";
import { selectOrganization } from "@/lib/data/organization-actions";
import { formatLongDate, formatNumber, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** How often the list refreshes while the tab is visible, so a new notification shows within a minute. */
export const REFRESH_MS = 60_000;

/** The settings of the notifications, linked at the bottom of the centre. */
export const SETTINGS_HREF = "/settings?tab=notifications";

type Notification = Schemas["Notification"];

/**
 * The notification centre in the top bar (C8): a bell with the unread count, and a list of the newest notifications.
 * Opening one marks it read and goes to its cause, in its organization; "Mark all as read" marks every one. The list
 * refreshes every minute while the tab is visible and whenever the centre opens. `initial` is the server's list; null
 * when it could not be loaded.
 */
export function NotificationCentre({
  initial,
  organizationId,
}: {
  initial: Schemas["NotificationList"] | null;
  /** The organization shown, so a notification of another one switches to it first. */
  organizationId?: string;
}) {
  const router = useRouter();
  const [list, setList] = useState(initial);
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  const refresh = useCallback(async () => {
    if (document.hidden) return;
    const next = await refreshNotifications().catch(() => null);
    if (next) setList(next);
  }, []);

  useEffect(() => {
    const timer = setInterval(refresh, REFRESH_MS);
    document.addEventListener("visibilitychange", refresh);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [refresh]);

  const unread = list?.unread_count ?? 0;

  /** Shows notifications as read before the server answers; the next refresh corrects a failure. */
  function markLocally(ids: ReadonlySet<string> | "all") {
    setList((current) => {
      if (!current) return current;
      const now = new Date().toISOString();
      let marked = 0;
      const data = current.data.map((notification) => {
        if (notification.read_at || (ids !== "all" && !ids.has(notification.id))) return notification;
        marked++;
        return { ...notification, read_at: now };
      });
      return { data, unread_count: ids === "all" ? 0 : Math.max(0, current.unread_count - marked) };
    });
  }

  function markAll() {
    if (pending || unread === 0) return;
    setError(null);
    const key = idempotency.keyFor({ read: "all" });
    startTransition(async () => {
      const result = await markNotificationsRead("all", key);
      if (!result.ok) {
        if (!result.keepKey) idempotency.reset();
        setError(result.error);
        return;
      }
      idempotency.reset();
      markLocally("all");
    });
  }

  function openNotification(notification: Notification) {
    setOpen(false);
    startTransition(async () => {
      if (!notification.read_at) {
        markLocally(new Set([notification.id]));
        await markNotificationsRead([notification.id], crypto.randomUUID());
      }
      if (!notification.link) return;
      if (notification.organization_id && organizationId && notification.organization_id !== organizationId) {
        const switched = await selectOrganization(notification.organization_id);
        if (!switched.ok) {
          setError(switched.error);
          setOpen(true);
          return;
        }
      }
      router.push(notification.link);
      router.refresh();
    });
  }

  return (
    <Popover
      open={open}
      onOpenChange={(next: boolean) => {
        setOpen(next);
        if (next) void refresh();
      }}
    >
      <PopoverTrigger
        render={<Button variant="ghost" size="icon" className="relative size-9 rounded-full" />}
        aria-label={unread > 0 ? t("notifications.openUnread", { count: formatNumber(unread) }) : t("notifications.open")}
      >
        <Bell className="size-[18px]" aria-hidden />
        {unread > 0 && (
          <span
            className="absolute -top-0.5 -right-0.5 grid h-4 min-w-4 place-items-center rounded-full bg-violet-600 px-1 text-[10px] font-medium text-white tabular-nums"
            aria-hidden
          >
            {unread > 99 ? "99+" : unread}
          </span>
        )}
      </PopoverTrigger>
      <PopoverContent align="end" className="w-[min(24rem,calc(100vw-2rem))] gap-0 p-0">
        <div className="flex items-center justify-between gap-2 border-b border-border px-3 py-2.5">
          <h2 className="text-sm font-medium">{t("notifications.title")}</h2>
          <Button variant="ghost" className="h-7 px-2 text-[13px] font-normal" disabled={pending || unread === 0} onClick={markAll}>
            {t("notifications.markAll")}
          </Button>
        </div>
        {error && (
          <p role="alert" className="px-3 pt-2 text-[13px] text-destructive">
            {t(error)}
          </p>
        )}
        {list === null ? (
          <p role="status" className="px-3 py-6 text-center text-[13px] text-muted-foreground">
            {t("notifications.unavailable")}
          </p>
        ) : list.data.length === 0 ? (
          <p className="px-3 py-6 text-center text-[13px] text-muted-foreground">{t("notifications.empty")}</p>
        ) : (
          <ul className="max-h-96 overflow-y-auto py-1" aria-label={t("notifications.title")}>
            {list.data.map((notification) => (
              <li key={notification.id}>
                <button
                  type="button"
                  onClick={() => openNotification(notification)}
                  className="flex w-full gap-2.5 px-3 py-2.5 text-left hover:bg-muted focus-visible:bg-muted focus-visible:outline-hidden"
                >
                  <span
                    className={`mt-1.5 size-2 shrink-0 rounded-full ${notification.read_at ? "bg-transparent" : "bg-violet-600"}`}
                    aria-hidden
                  />
                  <span className="flex min-w-0 flex-col gap-0.5">
                    <span className={`text-[13px] ${notification.read_at ? "" : "font-medium"}`}>
                      {!notification.read_at && <span className="sr-only">{t("notifications.unread")}: </span>}
                      {notification.title}
                    </span>
                    <span className="line-clamp-2 text-[12px] text-muted-foreground">{notification.body}</span>
                    <span className="text-[11px] text-muted-foreground">{formatLongDate(notification.created_at)}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
        <div className="border-t border-border px-3 py-2">
          <Link href={SETTINGS_HREF} onClick={() => setOpen(false)} className="text-[13px] text-link hover:underline">
            {t("notifications.settings")}
          </Link>
        </div>
      </PopoverContent>
    </Popover>
  );
}
