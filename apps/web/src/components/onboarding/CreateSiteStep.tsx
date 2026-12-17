"use client";

import { Button } from "@/components/ui/button";
import { AddWebsiteFields, useAddWebsite } from "@/components/websites/AddWebsiteForm";
import { t } from "@/lib/messages";

/** Onboarding's first step: adds a website, which then becomes the selected site of the next steps. */
export function CreateSiteStep({ existing }: { existing: readonly string[] }) {
  const form = useAddWebsite(existing);
  return (
    <div className="flex max-w-md flex-col gap-4">
      <AddWebsiteFields id="onboarding-site" form={form} autoFocus />
      <Button
        type="submit"
        form="onboarding-site"
        disabled={form.pending}
        className="h-9 w-fit bg-violet-600 px-3 font-normal text-white hover:bg-violet-700"
      >
        {form.pending ? t("websitesPage.adding") : t("websitesPage.add")}
      </Button>
    </div>
  );
}
