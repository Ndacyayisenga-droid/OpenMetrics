"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import type { PersonalDataGuard, ReportingCurrency } from "@/components/websites/fields";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for a website's settings page (/websites/[id]/settings). Like src/lib/data/site-actions.ts
// they run on the server with the user's session, and src/proxy.ts refuses cross-site writes before they run.
// Every write sends the caller's Idempotency-Key, so a double click or a retry applies the change once.

export type SettingsField = "name" | "timezone" | "reportingCurrency" | "personalDataGuard" | "hostname" | "environment";

export type SettingsResult =
  | { ok: true }
  | {
      ok: false;
      fieldErrors: Partial<Record<SettingsField, MessageKey>>;
      error?: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

export interface WebsiteUpdate {
  name?: string;
  timezone?: string;
  reporting_currency?: ReportingCurrency;
  personal_data_guard?: PersonalDataGuard;
}

/** Changes the website's name, timezone, reporting currency, personal-data guard or several of them. */
export async function updateWebsite(siteId: string, update: WebsiteUpdate, idempotencyKey: string): Promise<SettingsResult> {
  return run("siteSettings.saveFailed", async (source) => {
    await source.updateSite(siteId, update, idempotencyKey);
  });
}

/** The retention periods the API accepts, in months (contract, `RetentionMonths`). */
export type RetentionMonths = 1 | 3 | 6 | 12 | 24;

/**
 * Changes how many months of the website's data are kept. Lowering it hides older data at once, and the daily
 * retention job deletes it; the caller asks before lowering.
 */
export async function updateRetention(siteId: string, months: RetentionMonths, idempotencyKey: string): Promise<SettingsResult> {
  return run("retention.saveFailed", async (source) => {
    await source.updateSite(siteId, { retention_months: months }, idempotencyKey);
  });
}

/** Allows events from one more hostname. */
export async function addAllowedHostname(siteId: string, hostname: string, idempotencyKey: string): Promise<SettingsResult> {
  return run("siteSettings.hostnameAddFailed", async (source) => {
    await source.addHostname(siteId, hostname, idempotencyKey);
  });
}

/** Stops allowing a hostname; the API refuses to remove the last one. */
export async function removeAllowedHostname(siteId: string, hostname: string, idempotencyKey: string): Promise<SettingsResult> {
  return run("siteSettings.hostnameRemoveFailed", async (source) => {
    await source.removeHostname(siteId, hostname, idempotencyKey);
  });
}

/** Replaces the environment's tracking key; the previous one keeps working for `previousKeyGraceHours`. */
export async function rotateTrackingKey(
  siteId: string,
  environment: string,
  previousKeyGraceHours: number,
  idempotencyKey: string,
): Promise<SettingsResult> {
  return run("siteSettings.rotateFailed", async (source) => {
    await source.rotateTrackingKey(siteId, environment, previousKeyGraceHours, idempotencyKey);
  });
}

/** Adds an environment with its own tracking key, for example `staging`. */
export async function addEnvironment(siteId: string, name: string, idempotencyKey: string): Promise<SettingsResult> {
  return run("siteSettings.environmentAddFailed", async (source) => {
    await source.createEnvironment(siteId, name, idempotencyKey);
  });
}

/** Deletes an environment and its key; its events are hidden within minutes and deleted within 7 days. */
export async function deleteEnvironment(siteId: string, environment: string, idempotencyKey: string): Promise<SettingsResult> {
  return run("siteSettings.environmentDeleteFailed", async (source) => {
    await source.deleteEnvironment(siteId, environment, idempotencyKey);
  });
}

async function run(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<void>,
): Promise<SettingsResult> {
  try {
    await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

const POINTER_FIELDS: Record<string, SettingsField> = {
  "/name": "name",
  "/timezone": "timezone",
  "/reporting_currency": "reportingCurrency",
  "/personal_data_guard": "personalDataGuard",
  "/hostname": "hostname",
};

const FIELD_MESSAGES: Record<SettingsField, MessageKey> = {
  name: "websitesPage.nameInvalid",
  timezone: "websitesPage.timezoneInvalid",
  reportingCurrency: "siteSettings.reportingCurrencyInvalid",
  personalDataGuard: "siteSettings.personalDataGuardInvalid",
  hostname: "websitesPage.domainInvalid",
  environment: "siteSettings.environmentInvalid",
};

function failure(error: unknown, failed: MessageKey): { fieldErrors: Partial<Record<SettingsField, MessageKey>>; error?: MessageKey } {
  if (!(error instanceof ApiError)) return { fieldErrors: {}, error: failed };
  if (failed === "siteSettings.environmentAddFailed") {
    // The only field is the name; a conflict is a name the site has, or its tenth environment.
    if (error.code === "validation_failed") return { fieldErrors: { environment: FIELD_MESSAGES.environment } };
    if (error.code === "conflict") return { fieldErrors: {}, error: "siteSettings.environmentConflict" };
  }
  switch (error.code) {
    case "forbidden":
      return { fieldErrors: {}, error: "siteSettings.forbidden" };
    case "not_found":
      return { fieldErrors: {}, error: "siteSettings.notFound" };
    case "idempotency_key_in_use":
      return { fieldErrors: {}, error: "websitesPage.stillProcessing" };
    case "conflict":
      // Adding: the hostname is in use or the site has 20. Removing: it is the last one.
      return { fieldErrors: {}, error: failed === "siteSettings.hostnameRemoveFailed" ? "siteSettings.lastHostname" : "siteSettings.hostnameConflict" };
    case "validation_failed": {
      const fieldErrors: Partial<Record<SettingsField, MessageKey>> = {};
      for (const { pointer } of error.problem?.errors ?? []) {
        const field = POINTER_FIELDS[pointer];
        if (field) fieldErrors[field] = FIELD_MESSAGES[field];
      }
      return Object.keys(fieldErrors).length ? { fieldErrors } : { fieldErrors: {}, error: "websitesPage.addInvalid" };
    }
    default:
      return { fieldErrors: {}, error: failed };
  }
}
