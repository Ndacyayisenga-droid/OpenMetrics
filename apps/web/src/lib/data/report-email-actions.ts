"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { unstable_rethrow } from "next/navigation";
import { getPublicDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for the links in report emails (/emails/confirm and /emails/unsubscribe). Anyone with the link may
// use them, signed in or not: the token in the link is the only proof, so they call the backend without a session.
// The pages read the token from the URL fragment, which browsers never send to a server or put in a Referer header.

export type ReportEmailResult =
  | { ok: true; subscription: Schemas["ReportEmailSubscription"] }
  | { ok: false; error: MessageKey };

/** Confirms the address that the confirmation email went to. */
export async function confirmReportEmails(token: string): Promise<ReportEmailResult> {
  return run(token, (source) => source.confirmReportEmails(token));
}

/** Stops the emails of one schedule to the address the unsubscribe link went to. */
export async function unsubscribeReportEmails(token: string): Promise<ReportEmailResult> {
  return run(token, (source) => source.unsubscribeReportEmails(token));
}

/** The form of the tokens in the links (contracts/openapi.yaml, `ReportEmailToken`). */
const TOKEN = /^[A-Za-z0-9_-]{20,64}$/;

async function run(
  token: string,
  call: (source: Awaited<ReturnType<typeof getPublicDataSource>>) => Promise<Schemas["ReportEmailSubscription"]>,
): Promise<ReportEmailResult> {
  if (!TOKEN.test(token)) return { ok: false, error: "reportEmails.unknownLink" };
  try {
    return { ok: true, subscription: await call(await getPublicDataSource()) };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && (error.status === 404 || error.status === 400 || error.status === 422)) {
      return { ok: false, error: "reportEmails.unknownLink" };
    }
    return { ok: false, error: "reportEmails.failed" };
  }
}
