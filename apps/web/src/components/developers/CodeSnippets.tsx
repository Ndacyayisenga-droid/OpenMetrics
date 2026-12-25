"use client";

import Link from "next/link";
import { CopyButton } from "@/components/common/CopyButton";
import { Panel } from "@/components/common/Panel";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { t } from "@/lib/messages";
import type { TrackingSnippet } from "@/lib/tracking-snippet";

/** Code in tabs, one per framework, each with a copy button; by default the tracking snippet. */
export function SnippetTabs({ snippets, label = t("devPage.snippetLabel") }: { snippets: readonly TrackingSnippet[]; label?: string }) {
  return (
    <Tabs defaultValue={snippets[0]?.id} className="gap-4">
      <TabsList variant="line" className="h-9 w-full justify-start gap-5 overflow-x-auto border-b border-border px-0">
        {snippets.map((s) => (
          <TabsTrigger
            key={s.id}
            value={s.id}
            className="flex-none px-0 text-[13px] font-normal data-active:text-violet-600 after:bg-violet-600!"
          >
            {s.label}
          </TabsTrigger>
        ))}
      </TabsList>
      {snippets.map((s) => (
        <TabsContent key={s.id} value={s.id} className="relative">
          <pre
            className="min-h-40 overflow-x-auto rounded-lg bg-muted/60 p-4 pb-12 font-mono text-[12.5px] leading-relaxed text-foreground/85"
            aria-label={`${label}: ${s.label}`}
            // Focusable so keyboard users can scroll long lines (WCAG 2.1.1).
            tabIndex={0}
          >
            <code>{s.code}</code>
          </pre>
          <CopyButton text={s.code} className="absolute right-2.5 bottom-2.5" />
        </TabsContent>
      ))}
    </Tabs>
  );
}

/** The selected site's tracking snippet, or a hint to add a website when there is none. */
export function CodeSnippets({ snippets }: { snippets: readonly TrackingSnippet[] | null }) {
  return (
    <Panel title={t("devPage.trackingScript")} contentClassName="flex flex-col gap-4">
      {snippets ? (
        <SnippetTabs snippets={snippets} />
      ) : (
        <p className="text-sm text-muted-foreground">
          {t("devPage.noSite")}{" "}
          <Link href="/onboarding" className="text-link underline underline-offset-2">
            {t("devPage.addWebsite")}
          </Link>
        </p>
      )}
    </Panel>
  );
}
