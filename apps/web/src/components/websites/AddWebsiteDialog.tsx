"use client";

import { useState, type ReactElement } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";
import { AddWebsiteFields, useAddWebsite } from "@/components/websites/AddWebsiteForm";
import { t } from "@/lib/messages";

/** Adds a website in a dialog (AddWebsiteForm); the new site becomes the selected one. */
export function AddWebsiteDialog({ trigger, existing }: { trigger: ReactElement; existing: readonly string[] }) {
  const [open, setOpen] = useState(false);
  const form = useAddWebsite(existing, () => setOpen(false));

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        // While saving, the dialog stays open so the result can be shown.
        if (form.pending && !next) return;
        setOpen(next);
        if (!next) form.reset();
      }}
    >
      <DialogTrigger render={trigger} />
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("websitesPage.dialogTitle")}</DialogTitle>
          <DialogDescription>{t("websitesPage.dialogText")}</DialogDescription>
        </DialogHeader>
        <AddWebsiteFields id="add-website" form={form} autoFocus />
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose disabled={form.pending} render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button
            type="submit"
            form="add-website"
            disabled={form.pending}
            className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700"
          >
            {form.pending ? t("websitesPage.adding") : t("websitesPage.add")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
