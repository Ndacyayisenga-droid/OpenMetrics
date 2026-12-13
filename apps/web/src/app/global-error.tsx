"use client"; // Error boundaries must be Client Components.

import { RouteError } from "@/components/common/RouteError";
import { t } from "@/lib/messages";
import "./globals.css";

/**
 * Shown when the root layout itself fails. It replaces the whole document, so it
 * renders its own <html> and <body> and imports the global styles.
 */
export default function GlobalError({ error, retry }: { error: unknown; retry: () => void }) {
  return (
    <html lang="en" className="h-full antialiased">
      <body className="min-h-full bg-background">
        <title>{t("error.title")}</title>
        <RouteError error={error} retry={retry} />
      </body>
    </html>
  );
}
