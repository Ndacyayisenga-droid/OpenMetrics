"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { Trash2 } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { RemoveWebsiteDialog } from "@/components/websites/RemoveWebsiteDialog";
import { t } from "@/lib/messages";

/** Requests the site's deletion, then returns to the Websites page. */
export function DangerZoneCard({ site }: { site: { id: string; label: string } }) {
  const [removing, setRemoving] = useState(false);
  const router = useRouter();
  return (
    <Panel title={t("siteSettings.danger")} className="ring-red-200">
      <div className="flex flex-col items-start gap-4 sm:flex-row sm:items-center sm:justify-between">
        <p className="text-[13px] text-muted-foreground">{t("siteSettings.dangerText")}</p>
        <Button
          variant="outline"
          className="h-9 shrink-0 border-red-300 font-normal text-red-700 hover:bg-red-50 hover:text-red-800"
          onClick={() => setRemoving(true)}
        >
          <Trash2 className="size-4" aria-hidden />
          {t("websitesPage.remove")}
        </Button>
      </div>
      <RemoveWebsiteDialog site={site} open={removing} onOpenChange={setRemoving} onRemoved={() => router.push("/websites")} />
    </Panel>
  );
}
