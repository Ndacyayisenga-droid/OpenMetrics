"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { FunnelStepType } from "@/lib/data/types";
import type { MessageKey } from "@/lib/messages";

// Server actions for the Funnels page. Like src/lib/data/goal-actions.ts they run on the server with the user's
// session, src/proxy.ts refuses cross-site writes before they run, and every write sends the caller's
// Idempotency-Key, so a double click or a retry applies it once.

/** A step as the form has it: the path of a pageview step, the event name of an event step. */
export interface FunnelStepInput {
  type: FunnelStepType;
  target: string;
}

export interface FunnelInput {
  name: string;
  steps: FunnelStepInput[];
}

/** The form field an error belongs to: the name, or the target of a step by its index. */
export type FunnelField = "name" | number;

export type FunnelResult =
  | { ok: true; id: string }
  | {
      ok: false;
      error: MessageKey;
      /** The field to mark as invalid, if the error is about one. */
      field?: FunnelField;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Creates a funnel, or replaces the name and steps of `funnelId`. */
export async function saveFunnel(
  siteId: string,
  funnelId: string | null,
  input: FunnelInput,
  idempotencyKey: string,
): Promise<FunnelResult> {
  const funnel = {
    name: input.name.trim(),
    steps: input.steps.map((step) =>
      step.type === "pageview"
        ? { type: step.type, path: step.target.trim() }
        : { type: step.type, event_name: step.target.trim() },
    ),
  };
  return run("funnels.saveFailed", async (source) =>
    funnelId
      ? (await source.updateFunnel(siteId, funnelId, funnel, idempotencyKey)).id
      : (await source.createFunnel(siteId, funnel, idempotencyKey)).id,
  );
}

/** Deletes a funnel. */
export async function deleteFunnel(siteId: string, funnelId: string, idempotencyKey: string): Promise<FunnelResult> {
  return run("funnels.deleteFailed", async (source) => {
    await source.deleteFunnel(siteId, funnelId, idempotencyKey);
    return funnelId;
  });
}

async function run(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<string>,
): Promise<FunnelResult> {
  try {
    const id = await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true, id };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

const STEP_POINTER = /^\/steps\/(\d+)\/(path|event_name)$/;

function failure(error: unknown, failed: MessageKey): { error: MessageKey; field?: FunnelField } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      // The site has a funnel with this name, or already has 20.
      return { error: "funnels.conflict", field: "name" };
    case "forbidden":
      return { error: "funnels.forbidden" };
    case "not_found":
      return { error: "funnels.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/name")) return { error: "funnels.nameInvalid", field: "name" };
      if (pointers.includes("/steps")) return { error: "funnels.stepCount" };
      for (const pointer of pointers) {
        const step = STEP_POINTER.exec(pointer);
        if (step) {
          return { error: step[2] === "path" ? "goals.pathInvalid" : "goals.eventNameInvalid", field: Number(step[1]) };
        }
      }
      return { error: failed };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}
