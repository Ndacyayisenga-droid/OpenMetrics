import { ExternalLink } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { formatInstant } from "@/components/settings/data/shared";
import type { Legal } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

const LINKS: { key: keyof Legal["links"]; label: MessageKey }[] = [
  { key: "terms", label: "terms.linkTerms" },
  { key: "privacy", label: "terms.linkPrivacy" },
  { key: "dpa", label: "terms.linkDpa" },
  { key: "subprocessors", label: "legal.subprocessors" },
];

/** The legal pages on the website, and which version of the terms the user accepted when. */
export function LegalCard({ legal }: { legal: Legal }) {
  return (
    <Panel title={t("legal.title")}>
      <div className="flex flex-col gap-3 text-[13px]">
        {legal.terms?.acceptedAt && (
          <p className="text-muted-foreground">
            {t("terms.accepted", { version: legal.terms.version, time: formatInstant(legal.terms.acceptedAt) })}
          </p>
        )}
        <ul className="flex flex-col gap-1.5">
          {LINKS.map(({ key, label }) => (
            <li key={key}>
              <a href={legal.links[key]} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-link hover:underline">
                {t(label)}
                <ExternalLink className="size-3.5" aria-hidden />
                <span className="sr-only">{t("common.opensInNewTab")}</span>
              </a>
            </li>
          ))}
        </ul>
      </div>
    </Panel>
  );
}
