import { CopyButton } from "@/components/common/CopyButton";
import { Panel } from "@/components/common/Panel";
import { t } from "@/lib/messages";

/** The line that leaves out the tracker's events in one browser (tracker `IGNORE`), and the one that undoes it. */
export const EXCLUDE_BROWSER = 'localStorage.setItem("openmetrics_ignore", "1")';
export const INCLUDE_BROWSER = 'localStorage.removeItem("openmetrics_ignore")';

/**
 * How the owner leaves out their own visits: a line to run in the browser console on the website, which the tracker
 * reads before every send. It applies per browser and website, so it cannot be set from this page.
 */
export function OwnVisitsCard({ hostnames }: { hostnames: string[] }) {
  return (
    <Panel title={t("ownVisits.title")}>
      <div className="flex flex-col gap-3 text-[13px]">
        <p className="text-muted-foreground">{t("ownVisits.text", { hostname: hostnames[0] ?? "" })}</p>
        <div className="flex items-center gap-2 rounded-lg bg-muted/60 px-3 py-2">
          <code className="min-w-0 flex-1 truncate font-mono text-[12.5px]">{EXCLUDE_BROWSER}</code>
          <CopyButton text={EXCLUDE_BROWSER} />
        </div>
        <p className="text-muted-foreground">{t("ownVisits.undo")}</p>
        <code className="w-fit rounded-lg bg-muted/60 px-3 py-2 font-mono text-[12.5px]">{INCLUDE_BROWSER}</code>
        <p className="text-muted-foreground">{t("ownVisits.optOut")}</p>
      </div>
    </Panel>
  );
}
