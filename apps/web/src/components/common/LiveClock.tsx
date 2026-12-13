"use client";

import { useSyncExternalStore } from "react";
import { t } from "@/lib/messages";

function subscribe(callback: () => void) {
  const id = setInterval(callback, 1000);
  return () => clearInterval(id);
}

const timeFormat = new Intl.DateTimeFormat("en-US", {
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hour12: false,
});

/** "● Live 14:32:18" indicator. Renders a placeholder on the server to avoid hydration mismatch. */
export function LiveClock() {
  const now = useSyncExternalStore(
    subscribe,
    () => timeFormat.format(Math.floor(Date.now() / 1000) * 1000),
    () => "--:--:--",
  );
  return (
    <p className="flex items-center gap-2 text-[13px]" role="status">
      <span className="relative flex size-2">
        <span className="absolute inline-flex size-full animate-ping rounded-full bg-success opacity-40" />
        <span className="relative inline-flex size-2 rounded-full bg-success" />
      </span>
      <span className="text-success">{t("explorerPage.live")}</span>
      <span className="text-muted-foreground tabular-nums">{now}</span>
    </p>
  );
}
