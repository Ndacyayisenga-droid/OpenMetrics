"use client";

import { useEffect } from "react";
import { reportBrowserError } from "@/lib/browser-errors";

/**
 * Reports uncaught errors and unhandled promise rejections of the dashboard to error tracking (src/lib/browser-errors.ts).
 * Rendered by the dashboard layout only while error tracking is configured; renders nothing.
 */
export function BrowserErrorReporter() {
  useEffect(() => {
    const onError = (event: ErrorEvent) => {
      // A failed script or image load has no error; scripts of other origins show only "Script error.".
      if (event.error === undefined || event.error === null) return;
      reportBrowserError(event.error, "error");
    };
    const onRejection = (event: PromiseRejectionEvent) => reportBrowserError(event.reason, "unhandledrejection");
    window.addEventListener("error", onError);
    window.addEventListener("unhandledrejection", onRejection);
    return () => {
      window.removeEventListener("error", onError);
      window.removeEventListener("unhandledrejection", onRejection);
    };
  }, []);
  return null;
}
