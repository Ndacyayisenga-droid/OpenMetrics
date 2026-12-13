"use client";

import { useState } from "react";
import { Check, Send } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useEvents } from "@/components/common/EventsProvider";
import { useSites } from "@/components/common/SitesProvider";
import { t } from "@/lib/messages";

export function SendTestEventButton() {
  const { sendTestEvent } = useEvents();
  const { selected } = useSites();
  const [sent, setSent] = useState(false);

  return (
    <div className="flex items-center gap-3">
      <span className="text-[13px] text-success" role="status" aria-live="polite">
        {sent ? t("eventsPage.testSent", { site: selected }) : ""}
      </span>
      <Button
        className="h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700"
        onClick={() => {
          sendTestEvent(selected);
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
