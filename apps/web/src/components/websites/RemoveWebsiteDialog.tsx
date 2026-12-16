"use client";

import { useRef, useState, useTransition } from "react";
import { useQueryState } from "nuqs";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { removeWebsite } from "@/lib/data/site-actions";
import type { Website } from "@/lib/data/types";
import { siteParser } from "@/lib/search-params";
import { t, type MessageKey } from "@/lib/messages";

/**
 * Asks before removing a website, then requests its deletion through the API. The site disappears at once;
 * if it was the selected site, the selection falls back to the first site.
 */
export function RemoveWebsiteDialog({
  site,
  open,
  onOpenChange,
  onRemoved,
}: {
  site: Pick<Website, "id" | "label">;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /**
   * Called after the deletion was requested, instead of clearing the site selection: for example to leave
   * the removed site's settings page for a page without it.
   */
  onRemoved?: () => void;
}) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<MessageKey | null>(null);
  const [selected, setSelected] = useQueryState("site", siteParser);
  // One key per dialog: a double click or a retry removes the site once.
  const idempotencyKey = useRef<string | null>(null);

  function confirm() {
    idempotencyKey.current ??= crypto.randomUUID();
    const key = idempotencyKey.current;
    setError(null);
    startTransition(async () => {
      const result = await removeWebsite(site.id, key);
      if (!result.ok) {
        if (!result.keepKey) idempotencyKey.current = null;
        setError(result.error);
        return;
      }
      onOpenChange(false);
      if (onRemoved) {
        onRemoved();
        return;
      }
      // Not awaited, so the transition ends now (see AddWebsiteDialog).
      if (selected === site.id) void setSelected(null);
    });
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (pending && !next) return;
        if (!next) {
          setError(null);
          idempotencyKey.current = null;
        }
        onOpenChange(next);
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("websitesPage.removeTitle", { domain: site.label })}</DialogTitle>
          <DialogDescription>{t("websitesPage.removeText")}</DialogDescription>
        </DialogHeader>
        {error && (
          <p role="alert" className="text-[13px] text-destructive">
            {t(error)}
          </p>
        )}
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button
            onClick={confirm}
            disabled={pending}
            className="h-9 bg-red-700 font-normal text-white hover:bg-red-800"
          >
            {pending ? t("websitesPage.removing") : t("websitesPage.removeConfirm")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
