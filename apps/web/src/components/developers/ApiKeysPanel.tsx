"use client";

import { useState, useTransition, type FormEvent, type ReactNode } from "react";
import { Plus, RefreshCw, Trash2 } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { CopyButton } from "@/components/common/CopyButton";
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
  DialogTrigger,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { FieldError, MAX_NAME_LENGTH } from "@/components/websites/fields";
import {
  createApiKey,
  revokeApiKey,
  rotateApiKey,
  type ApiKeyField,
  type ApiKeyScope,
} from "@/lib/data/api-key-actions";
import { formatDateTime, formatLongDate, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

type ApiKey = Schemas["ApiKey"];

/** Hours the previous secret keeps working by default (contract, `previous_key_grace_hours`). */
const GRACE_HOURS = 24;

const SCOPES: { scope: ApiKeyScope; label: MessageKey }[] = [
  { scope: "events:write", label: "apiKeys.scopeEventsWrite" },
  { scope: "stats:read", label: "apiKeys.scopeStatsRead" },
  { scope: "schemas:read", label: "apiKeys.scopeSchemasRead" },
];

const primary = "h-9 bg-violet-600 font-normal text-white hover:bg-violet-700";

/** The secret of a key just created or rotated, shown once with a copy button. */
function SecretView({ name, secret }: { name: string; secret: string }) {
  return (
    <div className="flex flex-col gap-2">
      <p className="text-[13px] text-muted-foreground">{t("apiKeys.secretText")}</p>
      <div className="flex items-center gap-2 rounded-lg bg-muted/60 px-3 py-2">
        <code aria-label={t("apiKeys.secretLabel", { name })} className="min-w-0 flex-1 break-all font-mono text-sm">
          {secret}
        </code>
        <CopyButton text={secret} />
      </div>
    </div>
  );
}

/**
 * A dialog that cannot be closed while its action runs, and forgets its state when it closes, so a shown secret is
 * gone once the dialog is closed.
 */
function KeyDialog({
  trigger,
  title,
  description,
  pending,
  onClosed,
  children,
  open,
  setOpen,
}: {
  trigger: ReactNode;
  title: string;
  description: string;
  pending: boolean;
  onClosed: () => void;
  children: ReactNode;
  open: boolean;
  setOpen: (open: boolean) => void;
}) {
  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (pending && !next) return;
        setOpen(next);
        if (!next) onClosed();
      }}
    >
      {trigger}
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        {children}
      </DialogContent>
    </Dialog>
  );
}

function ErrorText({ error }: { error: MessageKey | null }) {
  if (!error) return null;
  return (
    <p role="alert" className="text-[13px] text-destructive">
      {t(error)}
    </p>
  );
}

function CreateDialog({ organizationId }: { organizationId: string }) {
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [scopes, setScopes] = useState<ApiKeyScope[]>(["events:write"]);
  const [error, setError] = useState<{ message: MessageKey; field?: ApiKeyField } | null>(null);
  const [created, setCreated] = useState<{ name: string; secret: string } | null>(null);
  const [pending, startTransition] = useTransition();

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const trimmed = name.trim();
    if (!trimmed || trimmed.length > MAX_NAME_LENGTH) {
      setError({ message: "apiKeys.nameInvalid", field: "name" });
      return;
    }
    if (scopes.length === 0) {
      setError({ message: "apiKeys.scopesInvalid", field: "scopes" });
      return;
    }
    setError(null);
    startTransition(async () => {
      const result = await createApiKey(organizationId, trimmed, scopes);
      if (!result.ok) {
        setError({ message: result.error, field: result.field });
        return;
      }
      setCreated({ name: result.key.name, secret: result.secret });
    });
  }

  function toggle(scope: ApiKeyScope, checked: boolean) {
    setScopes((current) => (checked ? [...current, scope] : current.filter((value) => value !== scope)));
  }

  return (
    <KeyDialog
      open={open}
      setOpen={setOpen}
      // The secret can show while the action's transition still refreshes the page; Done must close it then.
      pending={pending && created === null}
      onClosed={() => {
        setName("");
        setScopes(["events:write"]);
        setError(null);
        setCreated(null);
      }}
      title={created ? t("apiKeys.secretTitle") : t("apiKeys.createTitle")}
      description={created ? created.name : t("apiKeys.createText")}
      trigger={
        <DialogTrigger render={<Button className={primary} />}>
          <Plus className="size-4" aria-hidden />
          {t("apiKeys.create")}
        </DialogTrigger>
      }
    >
      {created ? (
        <>
          <SecretView name={created.name} secret={created.secret} />
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose render={<Button className={primary} />}>{t("apiKeys.done")}</DialogClose>
          </DialogFooter>
        </>
      ) : (
        <>
          <form id="api-key-create" onSubmit={submit} className="flex flex-col gap-4" noValidate>
            <div className="flex flex-col gap-2">
              <Label htmlFor="api-key-name" className="font-normal">
                {t("apiKeys.name")}
              </Label>
              <Input
                id="api-key-name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Checkout service"
                maxLength={MAX_NAME_LENGTH}
                aria-invalid={error?.field === "name" ? true : undefined}
                aria-describedby={error?.field === "name" ? "api-key-name-error" : "api-key-name-hint"}
                autoComplete="off"
                className="h-9"
              />
              {error?.field === "name" ? (
                <FieldError id="api-key-name-error" error={error.message} />
              ) : (
                <p id="api-key-name-hint" className="text-[13px] text-muted-foreground">
                  {t("apiKeys.nameHint")}
                </p>
              )}
            </div>
            <fieldset
              className="flex flex-col gap-2"
              aria-invalid={error?.field === "scopes" ? true : undefined}
              aria-describedby={error?.field === "scopes" ? "api-key-scopes-error" : undefined}
            >
              <legend className="mb-2 text-sm">{t("apiKeys.scopes")}</legend>
              {SCOPES.map(({ scope, label }) => (
                <label key={scope} className="flex cursor-pointer items-center gap-2.5 text-sm">
                  <input
                    type="checkbox"
                    checked={scopes.includes(scope)}
                    onChange={(e) => toggle(scope, e.target.checked)}
                    className="size-4 accent-violet-600"
                  />
                  <span>{t(label)}</span>
                  <code className="font-mono text-[12px] text-muted-foreground">{scope}</code>
                </label>
              ))}
              {error?.field === "scopes" && <FieldError id="api-key-scopes-error" error={error.message} />}
            </fieldset>
            {error && !error.field && <ErrorText error={error.message} />}
          </form>
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
              {t("common.cancel")}
            </DialogClose>
            <Button type="submit" form="api-key-create" disabled={pending} className={primary}>
              {pending ? t("apiKeys.creating") : t("apiKeys.createConfirm")}
            </Button>
          </DialogFooter>
        </>
      )}
    </KeyDialog>
  );
}

type Grace = "keep" | "stop";

function RotateDialog({ organizationId, apiKey }: { organizationId: string; apiKey: ApiKey }) {
  const [open, setOpen] = useState(false);
  const [grace, setGrace] = useState<Grace>("keep");
  const [error, setError] = useState<MessageKey | null>(null);
  const [secret, setSecret] = useState<string | null>(null);
  const [pending, startTransition] = useTransition();

  function confirm() {
    setError(null);
    startTransition(async () => {
      const result = await rotateApiKey(organizationId, apiKey.id, grace === "keep" ? GRACE_HOURS : 0);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      setSecret(result.secret);
    });
  }

  const option = (value: Grace, label: MessageKey, hint: MessageKey) => (
    <label
      className={cn(
        "flex cursor-pointer gap-3 rounded-lg border p-3 text-sm",
        grace === value ? "border-violet-400 bg-violet-50/60" : "border-border",
      )}
    >
      <input
        type="radio"
        name="api-key-grace"
        value={value}
        checked={grace === value}
        onChange={() => setGrace(value)}
        className="mt-0.5 accent-violet-600"
      />
      <span>
        <span className="block">{t(label)}</span>
        <span className="block text-[13px] text-muted-foreground">{t(hint)}</span>
      </span>
    </label>
  );

  return (
    <KeyDialog
      open={open}
      setOpen={setOpen}
      // As in CreateDialog: once the new secret shows, Done closes the dialog even while the page refreshes.
      pending={pending && secret === null}
      onClosed={() => {
        setGrace("keep");
        setError(null);
        setSecret(null);
      }}
      title={secret ? t("apiKeys.secretTitle") : t("apiKeys.rotateTitle", { name: apiKey.name })}
      description={secret ? apiKey.name : t("apiKeys.rotateText")}
      trigger={
        <DialogTrigger
          render={<Button variant="outline" size="sm" className="h-8 font-normal" aria-label={t("apiKeys.rotateLabel", { name: apiKey.name })} />}
        >
          <RefreshCw className="size-3.5" aria-hidden />
          {t("apiKeys.rotate")}
        </DialogTrigger>
      }
    >
      {secret ? (
        <>
          <SecretView name={apiKey.name} secret={secret} />
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose render={<Button className={primary} />}>{t("apiKeys.done")}</DialogClose>
          </DialogFooter>
        </>
      ) : (
        <>
          <fieldset className="flex flex-col gap-2.5">
            <legend className="sr-only">{t("apiKeys.rotateTitle", { name: apiKey.name })}</legend>
            {option("keep", "apiKeys.rotateGrace", "apiKeys.rotateGraceHint")}
            {option("stop", "apiKeys.rotateNow", "apiKeys.rotateNowHint")}
          </fieldset>
          <ErrorText error={error} />
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
              {t("common.cancel")}
            </DialogClose>
            <Button onClick={confirm} disabled={pending} className={primary}>
              {pending ? t("apiKeys.rotating") : t("apiKeys.rotateConfirm")}
            </Button>
          </DialogFooter>
        </>
      )}
    </KeyDialog>
  );
}

function RevokeDialog({ organizationId, apiKey }: { organizationId: string; apiKey: ApiKey }) {
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function confirm() {
    const key = idempotency.keyFor({ organizationId, keyId: apiKey.id });
    setError(null);
    startTransition(async () => {
      const result = await revokeApiKey(organizationId, apiKey.id, key);
      if (!result.ok) {
        if (!result.keepKey) idempotency.reset();
        setError(result.error);
        return;
      }
      idempotency.reset();
      setOpen(false);
    });
  }

  return (
    <KeyDialog
      open={open}
      setOpen={setOpen}
      pending={pending}
      onClosed={() => {
        setError(null);
        idempotency.reset();
      }}
      title={t("apiKeys.revokeTitle", { name: apiKey.name })}
      description={t("apiKeys.revokeText")}
      trigger={
        <DialogTrigger
          render={
            <Button
              variant="outline"
              size="sm"
              className="h-8 border-red-300 font-normal text-red-700 hover:bg-red-50 hover:text-red-800"
              aria-label={t("apiKeys.revokeLabel", { name: apiKey.name })}
            />
          }
        >
          <Trash2 className="size-3.5" aria-hidden />
          {t("apiKeys.revoke")}
        </DialogTrigger>
      }
    >
      <ErrorText error={error} />
      <DialogFooter className="-mx-6 -mb-6 px-6">
        <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
          {t("common.cancel")}
        </DialogClose>
        <Button onClick={confirm} disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
          {pending ? t("apiKeys.revoking") : t("apiKeys.revokeConfirm")}
        </Button>
      </DialogFooter>
    </KeyDialog>
  );
}

/**
 * The organization's secret API keys: their names, prefixes, scopes and last use, with dialogs to create, rotate and
 * revoke them. A secret is shown only in the dialog that created or rotated it.
 */
export function ApiKeysPanel({
  organizationId,
  keys,
  canManage,
}: {
  organizationId: string;
  keys: readonly ApiKey[];
  /** Whether the caller's role may create, rotate and revoke keys (`roleAccess().canManageSite`). */
  canManage: boolean;
}) {
  return (
    <Panel title={t("apiKeys.title")} action={canManage && <CreateDialog organizationId={organizationId} />}>
      <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("apiKeys.text")}</p>
      {!canManage && <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("apiKeys.readOnly")}</p>}
      {keys.length === 0 ? (
        <p className="text-sm text-muted-foreground">{t("apiKeys.empty")}</p>
      ) : (
        <ul className="flex flex-col divide-y divide-border/70" aria-label={t("apiKeys.title")}>
          {keys.map((apiKey) => (
            <li key={apiKey.id} className="flex flex-wrap items-center gap-x-6 gap-y-2 py-3">
              <div className="flex min-w-48 flex-1 flex-col gap-1">
                <span className="text-sm">{apiKey.name}</span>
                <span className="flex flex-wrap items-center gap-2 text-[13px] text-muted-foreground">
                  <code className="font-mono text-foreground/80">{apiKey.prefix}…</code>
                  {apiKey.scopes.map((scope) => (
                    <span key={scope} className="rounded bg-violet-50 px-1.5 py-0.5 font-mono text-[11px] text-violet-700">
                      {scope}
                    </span>
                  ))}
                </span>
                {apiKey.previous_key_expires_at && (
                  <span className="text-[13px] text-muted-foreground">
                    {t("apiKeys.previousKey", { date: formatDateTime(apiKey.previous_key_expires_at) })}
                  </span>
                )}
              </div>
              <dl className="grid grid-cols-[auto_auto] gap-x-3 text-[13px]">
                <dt className="text-muted-foreground">{t("apiKeys.columnCreated")}</dt>
                <dd>{formatLongDate(apiKey.created_at)}</dd>
                <dt className="text-muted-foreground">{t("apiKeys.columnLastUsed")}</dt>
                <dd>{apiKey.last_used_at ? formatDateTime(apiKey.last_used_at) : t("apiKeys.neverUsed")}</dd>
              </dl>
              {canManage && (
                <div className="flex gap-2">
                  <RotateDialog organizationId={organizationId} apiKey={apiKey} />
                  <RevokeDialog organizationId={organizationId} apiKey={apiKey} />
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
    </Panel>
  );
}
