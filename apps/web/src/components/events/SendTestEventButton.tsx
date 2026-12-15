"use client";

import { useState } from "react";
import { Check, Send } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useEvents } from "@/components/common/EventsProvider";
import { t } from "@/lib/messages";

/** Sends a simulated event for the selected site (`site`: its label). Replaced by the real Explorer feed in Phase 3. */
export function SendTestEventButton({ site }: { site: string }) {
  const { sendTestEvent } = useEvents();
  const [sent, setSent] = useState(false);

  return (
    <div className="flex items-center gap-3">
      <span className="text-[13px] text-success" role="status" aria-live="polite">
        {sent ? t("eventsPage.testSent", { site }) : ""}
      </span>
      <Button
        className="h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700"
        onClick={() => {
          sendTestEvent(site);
          setSent(true);
          setTimeout(() => setSent(false), 2500);
        }}
      >
        {sent ? <Check className="size-4" aria-hidden /> : <Send className="size-4" aria-hidden />}
        {t("eventsPage.sendTest")}
      </Button>
    </div>
  );
}
