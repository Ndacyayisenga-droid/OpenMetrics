import type { ReactNode } from "react";
import { docsUrl } from "@/lib/docs";
import { t } from "@/lib/messages";

/**
 * A link to a page of the documentation site, opened in a new tab so that the page the user is on (and anything typed
 * into it) stays where it was.
 */
export function DocsLink({ path, className, children }: { path: string; className?: string; children: ReactNode }) {
  return (
    <a href={docsUrl(path)} target="_blank" rel="noopener" className={className}>
      {children}
      <span className="sr-only"> {t("common.opensInNewTab")}</span>
    </a>
  );
}
