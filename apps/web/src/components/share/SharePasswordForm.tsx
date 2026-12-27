"use client";

import { useId, useState, useTransition, type FormEvent } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { unlockSharedDashboard } from "@/lib/data/shared-link-actions";
import { t, type MessageKey } from "@/lib/messages";

/** Asks for a shared link's password; a correct one keeps a grant for the link's page, which then reloads. */
export function SharePasswordForm({ token, siteName }: { token: string; siteName: string }) {
  const id = useId();
  const router = useRouter();
  const [password, setPassword] = useState("");
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    setError(null);
    startTransition(async () => {
      const result = await unlockSharedDashboard(token, password);
      if (result.ok) {
        setPassword("");
        router.refresh();
        return;
      }
      setError(result.error);
    });
  }

  return (
    <Card className="mx-auto w-full max-w-sm gap-5 px-6 py-8">
      <div className="flex flex-col gap-2 text-center">
        <h1 className="text-xl font-medium">{siteName}</h1>
        <p className="text-sm text-muted-foreground">{t("share.passwordText")}</p>
      </div>
      <form onSubmit={onSubmit} className="flex flex-col gap-3" aria-label={t("share.passwordForm")}>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-password`} className="font-normal">
            {t("share.password")}
          </Label>
          <Input
            id={`${id}-password`}
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            aria-invalid={error === "share.passwordWrong" || undefined}
            aria-describedby={error ? `${id}-error` : undefined}
            required
          />
        </div>
        {error && (
          <p id={`${id}-error`} role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
            {t(error)}
          </p>
        )}
        {/* violet-600: white text on the primary colour (#8b5cf6) misses the 4.5:1 contrast for small text. */}
        <Button type="submit" disabled={pending} className="h-10 bg-violet-600 hover:bg-violet-700">
          {pending ? t("share.checking") : t("share.open")}
        </Button>
      </form>
    </Card>
  );
}
