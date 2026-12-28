import type { MessageKey } from "@/lib/messages";

/** The public documentation's pages, in reading order. */
export const DOCS_PAGES: { href: string; title: MessageKey; summary: MessageKey }[] = [
  { href: "/docs/installation", title: "docs.installation.title", summary: "docs.installation.summary" },
  { href: "/docs/glossary", title: "docs.glossary.title", summary: "docs.glossary.summary" },
  { href: "/docs/privacy", title: "docs.privacy.title", summary: "docs.privacy.summary" },
  { href: "/docs/guarantees", title: "docs.guarantees.title", summary: "docs.guarantees.summary" },
  { href: "/docs/proxy", title: "docs.proxy.title", summary: "docs.proxy.summary" },
  { href: "/docs/stats-api", title: "docs.statsApi.title", summary: "docs.statsApi.summary" },
  { href: "/docs/support", title: "docs.support.title", summary: "docs.support.summary" },
];
