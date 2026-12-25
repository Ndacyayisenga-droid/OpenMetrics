"use client";

import { useState, useTransition } from "react";
import { Send } from "lucide-react";
import { Button } from "@/components/ui/button";
import { sendTestEvent } from "@/lib/data/playground-actions";
import { t } from "@/lib/messages";
import { TEST_EVENT_NAME } from "@/lib/playground";

type Outcome = { kind: "accepted" } | { kind: "rejected"; code: string } | { kind: "failed"; message: string } | null;

/**
 * Sends one `test_event` to the environment through the real pipeline (`POST /t/v1/events` with its tracking key), so it
 * shows in the live list, or in Rejected with its reason code, like an event from the site.
 */
export function SendTestEvent({ siteId, environment }: { siteId: string; environment: string | null }) {
  const [outcome, setOutcome] = useState<Outcome>(null);
  const [pending, startTransition] = useTransition();

  const send = () =>
    startTransition(async () => {
      const result = await sendTestEvent(siteId, environment);
      if (!result.ok) return setOutcome({ kind: "failed", message: t(result.error) });
      const { response } = result;
      if (response.accepted > 0) return setOutcome({ kind: "accepted" });
      setOutcome({ kind: "rejected", code: response.rejected[0]?.code ?? response.code ?? `HTTP ${response.status}` });
    });

  return (
    <div className="flex flex-wrap items-center gap-3">
      <span role="status" className="text-[13px] text-muted-foreground">
        {outcome?.kind === "accepted" && t("explorerPage.testEventAccepted", { name: TEST_EVENT_NAME })}
        {outcome?.kind === "rejected" && t("explorerPage.testEventRejected", { code: outcome.code })}
        {outcome?.kind === "failed" && outcome.message}
      </span>
      <Button type="button" variant="outline" onClick={send} disabled={pending} className="h-9 px-3 font-normal">
        <Send className="size-4" aria-hidden />
        {pending ? t("playground.sending") : t("explorerPage.sendTestEvent")}
      </Button>
    </div>
  );
}
