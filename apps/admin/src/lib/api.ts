/**
 * Calls the Admin API (contracts/admin-openapi.yaml) with the staff member's access token. Server only. In fixture
 * mode the fixtures answer (src/lib/fixtures.ts).
 */
import "server-only";
import { redirect } from "next/navigation";
import { connection } from "next/server";
import { adminApiUrl, fixturesEnabled } from "@/lib/config";
import { fixtureResponse } from "@/lib/fixtures";
import { requireAccessToken } from "@/lib/session";
import type { Problem } from "@/lib/types";

export type ApiResult<T> = { ok: true; data: T } | { ok: false; problem: Problem };

/** Sends a request; a `401` (an expired or revoked token) sends the staff member to sign in again. */
export async function adminApi<T>(method: "GET" | "POST", path: string, body?: unknown): Promise<ApiResult<T>> {
  // Per request, never at build time: the session and the data exist only then.
  await connection();
  const response = fixturesEnabled()
    ? fixtureResponse(method, path, body)
    : await fetch(`${adminApiUrl()}${path}`, {
        method,
        headers: {
          Authorization: `Bearer ${await requireAccessToken()}`,
          Accept: "application/json",
          ...(body === undefined ? {} : { "Content-Type": "application/json" }),
        },
        body: body === undefined ? undefined : JSON.stringify(body),
        cache: "no-store",
        signal: AbortSignal.timeout(15_000),
      });
  if (response.status === 401) redirect("/login");
  return toResult<T>(response);
}

/** The result of a response: its body, or its problem details. */
export async function toResult<T>(response: Response): Promise<ApiResult<T>> {
  const text = await response.text();
  const json: unknown = text ? safeJson(text) : null;
  if (response.ok) return { ok: true, data: json as T };
  const problem = (json && typeof json === "object" ? json : {}) as Partial<Problem>;
  return {
    ok: false,
    problem: {
      status: response.status,
      code: typeof problem.code === "string" ? problem.code : "internal_error",
      detail: typeof problem.detail === "string" ? problem.detail : undefined,
      errors: Array.isArray(problem.errors) ? problem.errors : undefined,
    },
  };
}

function safeJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

/** A message for staff about a refused call. */
export function describeProblem(problem: Problem): string {
  if (problem.code === "mfa_required") return "Sign in with a second factor to use the console.";
  if (problem.code === "forbidden") return "Your staff role does not allow this.";
  if (problem.code === "not_found") return "Not found.";
  if (problem.code === "rate_limited") {
    return `Too many requests in a minute. ${problem.detail ?? "Try again shortly."}`;
  }
  if (problem.code === "support_access_required") {
    return "The customer has not granted support access to this site. Ask an owner to grant it in Settings.";
  }
  if (problem.code === "conflict") return problem.detail ?? "That conflicts with the current state.";
  if (problem.code === "validation_failed" && problem.errors?.length) {
    return problem.errors.map((error) => `${error.pointer.replace(/^[#/]+/, "")}: ${error.detail ?? error.code}`)
      .join(" ");
  }
  return problem.detail ?? `The Admin API answered ${problem.status} (${problem.code}).`;
}
