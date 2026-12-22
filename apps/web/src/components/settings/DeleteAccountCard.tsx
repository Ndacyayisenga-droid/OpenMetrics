"use client";

import { useRef, useState, useTransition } from "react";
import { Trash2 } from "lucide-react";
import { Panel } from "@/components/common/Panel";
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
import { deleteAccount } from "@/lib/data/account-actions";
import { t, type MessageKey } from "@/lib/messages";

/** Deletes the signed-in user's account after a confirmation; the user is signed out on success. */
export function DeleteAccountCard() {
  const [open, setOpen] = useState(false);
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<MessageKey | null>(null);
  // One key per dialog: a double click or a retry requests the deletion once.
  const idempotencyKey = useRef<string | null>(null);

  function confirm() {
    idempotencyKey.current ??= crypto.randomUUID();
    const key = idempotencyKey.current;
    setError(null);
    startTransition(async () => {
      const result = await deleteAccount(key);
      if (!result.ok) {
        if (!result.keepKey) idempotencyKey.current = null;
        setError(result.error);
      }
    });
  }

  return (
    <Panel title={t("siteSettings.danger")} className="ring-red-200">
      <div className="flex flex-col items-start gap-4 sm:flex-row sm:items-center sm:justify-between">
        <p className="text-[13px] text-muted-foreground">{t("settingsPage.deleteAccountText")}</p>
        <Button
          variant="outline"
          className="h-9 shrink-0 border-red-300 font-normal text-red-700 hover:bg-red-50 hover:text-red-800"
          onClick={() => setOpen(true)}
        >
          <Trash2 className="size-4" aria-hidden />
          {t("settingsPage.deleteAccount")}
        </Button>
      </div>
      <Dialog
        open={open}
        onOpenChange={(next) => {
          if (pending && !next) return;
          if (!next) {
            setError(null);
            idempotencyKey.current = null;
          }
          setOpen(next);
        }}
      >
        <DialogContent className="gap-5 p-6 sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="text-base font-medium">{t("settingsPage.deleteAccountTitle")}</DialogTitle>
            <DialogDescription>{t("settingsPage.deleteAccountDialogText")}</DialogDescription>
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
            <Button onClick={confirm} disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
              {pending ? t("settingsPage.deletingAccount") : t("settingsPage.deleteAccountConfirm")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </Panel>
  );
}
