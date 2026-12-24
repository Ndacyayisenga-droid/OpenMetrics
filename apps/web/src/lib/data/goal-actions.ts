"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { GoalCountBy, GoalType } from "@/lib/data/types";
import type { MessageKey } from "@/lib/messages";

// Server actions for the Goals page. Like src/lib/data/segment-actions.ts they run on the server with the user's
// session, src/proxy.ts refuses cross-site writes before they run, and every write sends the caller's
// Idempotency-Key, so a double click or a retry applies it once.

/** A goal as the form has it: the path for a pageview goal, the event name for the other types. */
export interface GoalInput {
  name: string;
  type: GoalType;
  target: string;
  countBy: GoalCountBy;
}

/** The form field an error belongs to. */
export type GoalField = "name" | "target";

export type GoalResult =
  | { ok: true }
  | {
      ok: false;
      error: MessageKey;
      /** The field to mark as invalid, if the error is about one. */
      field?: GoalField;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Creates a goal, or replaces the definition of `goalId`. */
export async function saveGoal(
  siteId: string,
  goalId: string | null,
  input: GoalInput,
  idempotencyKey: string,
): Promise<GoalResult> {
  const goal = {
    name: input.name.trim(),
    type: input.type,
    count_by: input.countBy,
    ...(input.type === "pageview" ? { path: input.target.trim() } : { event_name: input.target.trim() }),
  };
  return run("goals.saveFailed", async (source) => {
    if (goalId) await source.updateGoal(siteId, goalId, goal, idempotencyKey);
    else await source.createGoal(siteId, goal, idempotencyKey);
  });
}

/** Deletes a goal. */
export async function deleteGoal(siteId: string, goalId: string, idempotencyKey: string): Promise<GoalResult> {
  return run("goals.deleteFailed", async (source) => {
    await source.deleteGoal(siteId, goalId, idempotencyKey);
  });
}

async function run(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<void>,
): Promise<GoalResult> {
  try {
    await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): { error: MessageKey; field?: GoalField } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      // The site has a goal with this name, or already has 20.
      return { error: "goals.conflict", field: "name" };
    case "forbidden":
      return { error: "goals.forbidden" };
    case "not_found":
      return { error: "goals.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/name")) return { error: "goals.nameInvalid", field: "name" };
      if (pointers.includes("/path")) return { error: "goals.pathInvalid", field: "target" };
      if (pointers.includes("/event_name")) return { error: "goals.eventNameInvalid", field: "target" };
      return { error: failed };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}
