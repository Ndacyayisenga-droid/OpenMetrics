import { t } from "@/lib/messages";

/**
 * The first Tab stop of a page: past the navigation to the page's `<main id="main" tabIndex={-1}>` (WCAG 2.4.1).
 * Off screen until it has the focus.
 */
export function SkipLink() {
  return (
    <a
      href="#main"
      className="fixed top-3 left-3 z-50 -translate-y-24 rounded-lg bg-background px-4 py-2 text-sm font-medium shadow-md ring-2 ring-violet-600 outline-none focus:translate-y-0"
    >
      {t("nav.skipToMain")}
    </a>
  );
}
