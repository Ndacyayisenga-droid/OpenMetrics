import type { Schemas } from "@openmetrics/api-client";
import { useSyncExternalStore } from "react";
import { t, type MessageKey } from "@/lib/messages";

export type ReportingCurrency = Schemas["ReportingCurrency"];

/** What ingest does with property values that look like personal data (contracts/openapi.yaml, `PersonalDataGuard`). */
export type PersonalDataGuard = Schemas["PersonalDataGuard"];

/** The currencies revenue can be reported in, the euro first (contracts/openapi.yaml, `ReportingCurrency`). */
export const REPORTING_CURRENCIES = [
  "EUR", "AUD", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK", "GBP", "HKD", "HUF", "IDR", "ILS", "INR", "ISK",
  "JPY", "KRW", "MXN", "MYR", "NOK", "NZD", "PHP", "PLN", "RON", "SEK", "SGD", "THB", "TRY", "USD", "ZAR",
] as const satisfies readonly ReportingCurrency[];

// Fails to compile when the contract adds a currency that the list above does not have.
const allCurrencies: [Exclude<ReportingCurrency, (typeof REPORTING_CURRENCIES)[number]>] extends [never] ? true : never = true;
void allCurrencies;

/** "EUR – Euro": the code and the currency's name in the interface's language. */
export function currencyLabel(code: string): string {
  const name = new Intl.DisplayNames(["en"], { type: "currency" }).of(code);
  return name && name !== code ? `${code} – ${name}` : code;
}

// Form parts shared by the Add Website dialog and a website's settings page.

export const DOMAIN_RE = /^(?!-)(?:[a-z0-9-]{1,63}\.)+[a-z]{2,}$/;

export const MAX_NAME_LENGTH = 100;

/** A domain as typed or pasted, without scheme, path or a trailing dot. */
export function normalise(input: string): string {
  return input.trim().toLowerCase().replace(/^https?:\/\//, "").replace(/[/?#].*$/, "").replace(/\.$/, "");
}

/**
 * The browser's IANA timezones and the user's own. `current`, a site's saved timezone, is listed even if
 * the browser does not know it, so the select never shows a different value than the one saved.
 */
function timezones(current?: string): string[] {
  const zones = Intl.supportedValuesOf("timeZone");
  const extra = [ownTimezone(), current].filter((zone): zone is string => !!zone && !zones.includes(zone));
  return [...new Set([...extra, ...zones])];
}

/** The user's own timezone, as the browser knows it. */
export const ownTimezone = (): string => Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";

const noSubscription = () => () => {};
const clientLists = new Map<string, string[]>();
const serverLists = new Map<string, string[]>();
const cached = (lists: Map<string, string[]>, current: string, make: () => string[]) => {
  let list = lists.get(current);
  if (!list) lists.set(current, (list = make()));
  return list;
};

/**
 * The timezone options of a select that is also rendered on the server. The server and the browser know
 * different timezones (the user's own, and the ICU version), so the server renders only `current` and the
 * browser the full list after hydration; both lists start the same way, so hydration never mismatches.
 */
export function useTimezoneOptions(current: string): string[] {
  return useSyncExternalStore(
    noSubscription,
    () => cached(clientLists, current, () => timezones(current)),
    () => cached(serverLists, current, () => [current]),
  );
}

/** The user's own timezone, for a form also rendered on the server: UTC there and until hydration. */
export function useOwnTimezone(): string {
  return useSyncExternalStore(noSubscription, ownTimezone, () => "UTC");
}

export const selectClass =
  "h-9 w-full min-w-0 rounded-lg border border-input bg-transparent px-2.5 text-base outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20 md:text-sm";

export function FieldError({ id, error }: { id: string; error: MessageKey | undefined }) {
  if (!error) return null;
  return (
    <p id={id} className="text-[13px] text-destructive">
      {t(error)}
    </p>
  );
}
