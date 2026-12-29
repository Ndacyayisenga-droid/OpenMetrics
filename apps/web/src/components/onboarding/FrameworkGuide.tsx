import Link from "next/link";
import { CopyButton } from "@/components/common/CopyButton";
import { DocsLink } from "@/components/common/DocsLink";
import { FRAMEWORK_LABELS, type FrameworkGuide as Guide } from "@/lib/onboarding-guide";
import { t } from "@/lib/messages";
import { FRAMEWORKS, withSite, type Framework } from "@/lib/search-params";
import { cn } from "@/lib/utils";

/** The link to onboarding with `framework`'s guide, keeping the site. */
export function frameworkHref(siteId: string, framework: Framework): string {
  return `${withSite("/onboarding", siteId)}&framework=${framework}`;
}

/**
 * Onboarding's second step: a choice of framework, as links (`?framework=`, so a guide can be shared and the back
 * button works), and that framework's steps with the site's key filled in.
 */
export function FrameworkGuide({ siteId, guide }: { siteId: string; guide: Guide }) {
  const label = t(FRAMEWORK_LABELS[guide.framework]);
  return (
    <div className="flex flex-col gap-4">
      <nav aria-label={t("onboarding.frameworkLabel")}>
        <ul className="flex flex-wrap gap-2">
          {FRAMEWORKS.map((framework) => {
            const current = framework === guide.framework;
            return (
              <li key={framework}>
                <Link
                  href={frameworkHref(siteId, framework)}
                  scroll={false}
                  aria-current={current ? "true" : undefined}
                  className={cn(
                    "inline-flex h-8 items-center rounded-full border px-3 text-[13px] outline-none focus-visible:ring-3 focus-visible:ring-ring/50",
                    current ? "border-violet-600 bg-violet-50 text-violet-800" : "border-border text-foreground/80 hover:bg-muted",
                  )}
                >
                  {t(FRAMEWORK_LABELS[framework])}
                </Link>
              </li>
            );
          })}
        </ul>
      </nav>
      <ol className="flex flex-col gap-4" aria-label={t("onboarding.guideLabel", { framework: label })}>
        {guide.steps.map((step, index) => (
          <li key={step.text} className="flex flex-col gap-2">
            <p className="text-sm">
              <span className="mr-1.5 font-medium text-violet-700">{index + 1}.</span>
              {t(step.text)}
            </p>
            {step.code && (
              <div className="relative">
                <pre
                  className="overflow-x-auto rounded-lg bg-muted/60 p-4 pb-12 font-mono text-[12.5px] leading-relaxed text-foreground/85 outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
                  aria-label={`${t("devPage.snippetLabel")}: ${step.codeLabel ?? label}`}
                  // Focusable so keyboard users can scroll long lines (WCAG 2.1.1).
                  tabIndex={0}
                >
                  <code>{step.code}</code>
                </pre>
                <CopyButton text={step.code} className="absolute right-2.5 bottom-2.5" />
              </div>
            )}
          </li>
        ))}
      </ol>
      <p className="text-[13px]">
        <DocsLink path={guide.docs} className="text-link underline underline-offset-2">
          {t("onboarding.guideDocs", { framework: label })}
        </DocsLink>
      </p>
    </div>
  );
}
