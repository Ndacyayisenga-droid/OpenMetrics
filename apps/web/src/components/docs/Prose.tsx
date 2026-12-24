import type { ReactNode } from "react";

/**
 * Long-form documentation text: headings, paragraphs, lists, tables and code with one consistent style. The pages
 * under app/(docs) are whole documents written in English, like docs/metrics.md; the navigation and titles around
 * them come from the message catalogue.
 */
export function Prose({ children }: { children: ReactNode }) {
  return (
    <article
      className={[
        "flex flex-col gap-4 text-[15px] leading-relaxed",
        "[&_h2]:mt-6 [&_h2]:scroll-mt-6 [&_h2]:text-xl [&_h2]:font-medium",
        "[&_h3]:mt-2 [&_h3]:font-medium",
        "[&_ul]:flex [&_ul]:list-disc [&_ul]:flex-col [&_ul]:gap-1.5 [&_ul]:pl-5",
        "[&_ol]:flex [&_ol]:list-decimal [&_ol]:flex-col [&_ol]:gap-1.5 [&_ol]:pl-5",
        "[&_a]:text-violet-700 [&_a]:underline [&_a]:underline-offset-2",
        "[&_:not(pre)>code]:rounded [&_:not(pre)>code]:bg-muted [&_:not(pre)>code]:px-1 [&_:not(pre)>code]:font-mono [&_:not(pre)>code]:text-[13px]",
        "[&_table]:w-full [&_table]:text-left [&_table]:text-sm",
        "[&_th]:border-b [&_th]:border-border [&_th]:py-2 [&_th]:pr-4 [&_th]:align-top [&_th]:font-medium",
        "[&_td]:border-b [&_td]:border-border/60 [&_td]:py-2 [&_td]:pr-4 [&_td]:align-top",
      ].join(" ")}
    >
      {children}
    </article>
  );
}

/** A block of code, scrollable sideways and focusable so keyboard users can scroll it too. */
export function CodeBlock({ label, children }: { label: string; children: string }) {
  return (
    <pre
      aria-label={label}
      tabIndex={0}
      className="overflow-x-auto rounded-lg bg-muted/60 p-4 font-mono text-[12.5px] leading-relaxed text-foreground/85 outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
    >
      <code>{children}</code>
    </pre>
  );
}

/** A wide table, scrollable sideways on small screens. */
export function WideTable({ children }: { children: ReactNode }) {
  return (
    <div className="overflow-x-auto rounded-md outline-none focus-visible:ring-3 focus-visible:ring-ring/50" tabIndex={0}>
      {children}
    </div>
  );
}
