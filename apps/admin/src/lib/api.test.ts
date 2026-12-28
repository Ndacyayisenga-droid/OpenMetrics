import { describe, expect, it } from "vitest";
import { describeProblem, toResult } from "@/lib/api";

describe("toResult", () => {
  it("returns the body of a success", async () => {
    expect(await toResult(new Response('{"data":[]}', { status: 200 }))).toEqual({ ok: true, data: { data: [] } });
  });

  it("returns the problem of an error, also without a body", async () => {
    const body = JSON.stringify({ code: "mfa_required", detail: "Second factor.", status: 403 });

    expect(await toResult(new Response(body, { status: 403 }))).toEqual({
      ok: false,
      problem: { status: 403, code: "mfa_required", detail: "Second factor.", errors: undefined },
    });
    expect(await toResult(new Response("bad gateway", { status: 502 }))).toEqual({
      ok: false,
      problem: { status: 502, code: "internal_error", detail: undefined, errors: undefined },
    });
  });
});

describe("describeProblem", () => {
  it("explains a missing second factor and a role that is too low", () => {
    expect(describeProblem({ status: 403, code: "mfa_required" })).toMatch(/second factor/);
    expect(describeProblem({ status: 403, code: "forbidden" })).toMatch(/role/);
  });

  it("lists invalid fields", () => {
    expect(describeProblem({
      status: 422,
      code: "validation_failed",
      errors: [{ pointer: "/ends_on", code: "out_of_range", detail: "Must be after today." }],
    })).toBe("ends_on: Must be after today.");
  });
});
