import type { Metadata } from "next";
import type { ReactNode } from "react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { Card } from "@/components/ui/card";
import {
  GLOSSARY_IDS,
  GROUND_RULES,
  LIMITATIONS,
  glossaryDefinition,
  glossaryShownOn,
  glossaryTerm,
} from "@/lib/glossary";
import { t, type MessageKey } from "@/lib/messages";

export const metadata: Metadata = { title: t("glossary.title") };

function Section({ id, title, children }: { id: string; title: MessageKey; children: ReactNode }) {
  return (
    <Card aria-labelledby={id} className="gap-4 px-6 py-6">
      <h2 id={id} className="text-lg font-medium">
        {t(title)}
      </h2>
      {children}
    </Card>
  );
}

/** The Phase 1 metric glossary (docs/metrics.md): what each number means, and its known limitations. */
export default function GlossaryPage() {
  return (
    <PageShell>
      <PageHeader title={t("glossary.title")} subtitle={t("glossary.subtitle")} />

      <nav aria-label={t("glossary.index")}>
        <ul className="flex flex-wrap gap-2">
          {GLOSSARY_IDS.map((id) => (
            <li key={id}>
              <a
                href={`#${id}`}
                className="inline-flex rounded-full border border-border bg-card px-3 py-1 text-[13px] hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none"
              >
                {t(glossaryTerm(id))}
              </a>
            </li>
          ))}
        </ul>
      </nav>

      <Section id="definitions-title" title="glossary.definitions.title">
        <dl className="flex flex-col divide-y divide-border">
          {GLOSSARY_IDS.map((id) => (
            // The info buttons link here; the highlight shows which entry the link pointed at.
            <div key={id} id={id} className="scroll-mt-6 py-4 first:pt-0 last:pb-0 target:bg-violet-50 target:px-3 target:first:pt-3 target:last:pb-3">
              <dt className="font-medium">{t(glossaryTerm(id))}</dt>
              <dd className="mt-1 text-sm leading-relaxed">{t(glossaryDefinition(id))}</dd>
              <dd className="mt-1 text-[13px] text-muted-foreground">
                {t("glossary.shownOn")}: {t(glossaryShownOn(id))}
              </dd>
            </div>
          ))}
        </dl>
      </Section>

      <Section id="rules-title" title="glossary.rules.title">
        <p className="text-sm text-muted-foreground">{t("glossary.rules.intro")}</p>
        <ul className="flex list-disc flex-col gap-2 pl-5 text-sm leading-relaxed">
          {GROUND_RULES.map((rule) => (
            <li key={rule}>
              <strong className="font-medium">{t(`glossary.rule.${rule}.title`)}</strong> {t(`glossary.rule.${rule}.text`)}
            </li>
          ))}
        </ul>
      </Section>

      <Section id="identification-title" title="glossary.identification.title">
        <p className="text-sm leading-relaxed">{t("glossary.identification.text")}</p>
      </Section>

      <Section id="why-title" title="glossary.why.title">
        <p className="text-sm leading-relaxed">{t("glossary.why.text")}</p>
        <p className="text-sm leading-relaxed text-muted-foreground">{t("glossary.why.example")}</p>
      </Section>

      <Section id="limitations-title" title="glossary.limitations.title">
        <p className="text-sm text-muted-foreground">{t("glossary.limitations.intro")}</p>
        <table className="w-full text-left text-sm">
            <thead className="text-[13px] text-muted-foreground">
              <tr>
                <th scope="col" className="pb-2 font-normal">{t("glossary.limitations.effect")}</th>
                <th scope="col" className="pb-2 font-normal">{t("glossary.limitations.direction")}</th>
                <th scope="col" className="pb-2 font-normal">{t("glossary.limitations.cause")}</th>
              </tr>
            </thead>
            <tbody>
              {LIMITATIONS.map((row) => (
                <tr key={row} className="border-t border-border/60 align-top">
                  <th scope="row" className="py-2.5 pr-4 font-normal">{t(`glossary.limitation.${row}.effect`)}</th>
                  <td className="py-2.5 pr-4">{t(`glossary.limitation.${row}.direction`)}</td>
                  <td className="py-2.5">{t(`glossary.limitation.${row}.cause`)}</td>
                </tr>
              ))}
            </tbody>
        </table>
        <p className="text-sm">{t("glossary.limitations.events")}</p>
      </Section>
    </PageShell>
  );
}
