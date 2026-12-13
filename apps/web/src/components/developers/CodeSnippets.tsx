"use client";

import { CircleCheck } from "lucide-react";
import { CopyButton } from "@/components/common/CopyButton";
import { Panel } from "@/components/common/Panel";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
// TODO(P1-35, #65): build the snippets from the site's tracking key.
import { codeSnippets } from "@/lib/app-data";
import { t } from "@/lib/messages";

export function CodeSnippets() {
  return (
    <Panel title={t("devPage.trackingScript")} contentClassName="flex flex-col gap-4">
      <Tabs defaultValue="js" className="gap-4">
        <TabsList variant="line" className="h-9 w-full justify-start gap-5 overflow-x-auto border-b border-border px-0">
          {codeSnippets.map((s) => (
            <TabsTrigger
              key={s.id}
              value={s.id}
              className="flex-none px-0 text-[13px] font-normal data-active:text-violet-600 after:bg-violet-600!"
            >
              {s.label}
            </TabsTrigger>
          ))}
        </TabsList>
        {codeSnippets.map((s) => (
          <TabsContent key={s.id} value={s.id} className="relative">
            <pre
              className="min-h-40 overflow-x-auto rounded-lg bg-muted/60 p-4 pb-12 font-mono text-[12.5px] leading-relaxed text-foreground/85"
              aria-label={`${t("devPage.snippetLabel")}: ${s.label}`}
              // Focusable so keyboard users can scroll long lines (WCAG 2.1.1).
              tabIndex={0}
            >
              <code>{s.code}</code>
            </pre>
            <CopyButton text={s.code} className="absolute right-2.5 bottom-2.5" />
          </TabsContent>
        ))}
      </Tabs>
      <p className="flex items-center gap-2.5 rounded-lg bg-emerald-50 px-3.5 py-2.5 text-[13px] text-emerald-800 ring-1 ring-emerald-100">
        <CircleCheck className="size-4 text-emerald-600" aria-hidden />
        {t("devPage.scriptReady")}
      </p>
    </Panel>
  );
}
