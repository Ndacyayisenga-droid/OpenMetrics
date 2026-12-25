import { describe, expect, it } from "vitest";
import {
  checkDraft,
  emptyProperty,
  MAX_PROPERTIES,
  parseAllowedValues,
  suggestProperties,
  suggestType,
  toDraft,
  toPropertyInputs,
  type PropertyDraft,
  type SchemaDraft,
} from "@/lib/schema-draft";

const seenAt = "2026-12-20T10:00:00Z";
const observed = (path: string, ...types: string[]) => ({ path, types, lastSeenAt: seenAt });
const property = (change: Partial<PropertyDraft>): PropertyDraft => ({ ...emptyProperty(), path: "plan", ...change });
const draft = (change: Partial<SchemaDraft> = {}): SchemaDraft => ({ eventName: "signup", description: "", properties: [], ...change });

describe("suggestType", () => {
  it.each([
    [["string"], "string", false],
    [["integer", "null"], "integer", false],
    [["null"], "string", false],
    [["integer", "decimal"], "decimal", false],
    [["integer[]", "decimal[]"], "decimal[]", false],
    [["boolean[]"], "boolean[]", false],
    [["string", "integer"], "string", true],
    [["integer", "string[]"], "integer", true],
    [["decimal", "integer", "string"], "decimal", true],
    // A type no schema has (a newer tracker) beside one it has: suggested, but to be checked.
    [["string", "object"], "string", true],
  ])("suggests for %j: %s (conflict %s)", (seen, type, conflict) => {
    expect(suggestType(seen)).toEqual({ type, conflict });
  });
});

describe("suggestProperties", () => {
  it("suggests each path with its type, none required, and points out mixed types", () => {
    // WHEN
    const { properties, truncated } = suggestProperties([
      observed("coupon", "string", "integer"),
      observed("seats", "integer", "decimal"),
      observed("trial", "boolean"),
    ]);

    // THEN
    expect(truncated).toBe(false);
    expect(properties.map(({ path, type, required, seenTypes }) => ({ path, type, required, seenTypes }))).toEqual([
      { path: "coupon", type: "string", required: false, seenTypes: ["string", "integer"] },
      { path: "seats", type: "decimal", required: false, seenTypes: [] },
      { path: "trial", type: "boolean", required: false, seenTypes: [] },
    ]);
  });

  it("leaves out a path that is the start of another", () => {
    const { properties } = suggestProperties([observed("cart", "string"), observed("cart.total", "decimal"), observed("cartel", "string")]);
    expect(properties.map((p) => p.path)).toEqual(["cart.total", "cartel"]);
  });

  it("suggests at most the most properties a schema can have", () => {
    const many = Array.from({ length: MAX_PROPERTIES + 1 }, (_, i) => observed(`p${i}`, "string"));
    const { properties, truncated } = suggestProperties(many);
    expect(properties).toHaveLength(MAX_PROPERTIES);
    expect(truncated).toBe(true);
    expect(suggestProperties(many.slice(0, MAX_PROPERTIES)).truncated).toBe(false);
  });
});

describe("parseAllowedValues", () => {
  it("reads comma-separated values for the type", () => {
    expect(parseAllowedValues({ type: "string", allowedValues: " free, pro ,,team " })).toEqual(["free", "pro", "team"]);
    expect(parseAllowedValues({ type: "integer[]", allowedValues: "1, 2" })).toEqual([1, 2]);
    expect(parseAllowedValues({ type: "decimal", allowedValues: "0.5" })).toEqual([0.5]);
    expect(parseAllowedValues({ type: "string", allowedValues: " , " })).toBeNull();
    expect(parseAllowedValues({ type: "boolean", allowedValues: "true" })).toBeNull();
  });
});

describe("checkDraft", () => {
  it("accepts a valid schema", () => {
    expect(checkDraft(draft({ properties: [property({ type: "integer", allowedValues: "1, 2" }), property({ path: "cart.total" })] }))).toBeNull();
  });

  it.each([
    [draft({ eventName: "sign up" }), { field: "eventName", error: "schemas.error.eventName" }],
    [draft({ eventName: "" }), { field: "eventName", error: "schemas.error.eventName" }],
    [draft({ description: "x".repeat(501) }), { field: "description", error: "schemas.error.description" }],
    [draft({ properties: Array.from({ length: 51 }, (_, i) => property({ path: `p${i}` })) }), { field: "properties", error: "schemas.error.tooMany" }],
    [draft({ properties: [property({ path: "1plan" })] }), { field: 0, error: "schemas.error.path" }],
    [draft({ properties: [property({ path: "a.b.c.d" })] }), { field: 0, error: "schemas.error.path" }],
    [draft({ properties: [property({}), property({ path: " plan " })] }), { field: 1, error: "schemas.error.duplicatePath" }],
    [draft({ properties: [property({ path: "cart" }), property({ path: "cart.total" })] }), { field: 0, error: "schemas.error.nestedPath" }],
    [draft({ properties: [property({ type: "integer", allowedValues: "1.5" })] }), { field: 0, error: "schemas.error.allowedValues" }],
    [draft({ properties: [property({ type: "decimal", allowedValues: "abc" })] }), { field: 0, error: "schemas.error.allowedValues" }],
    [draft({ properties: [property({ allowedValues: "a, a" })] }), { field: 0, error: "schemas.error.allowedValues" }],
    [draft({ properties: [property({ allowedValues: "x".repeat(1025) })] }), { field: 0, error: "schemas.error.allowedValues" }],
    [draft({ properties: [property({ allowedValues: Array.from({ length: 101 }, (_, i) => `v${i}`).join(",") })] }), { field: 0, error: "schemas.error.allowedValues" }],
    [draft({ properties: [property({ description: "x".repeat(501) })] }), { field: 0, error: "schemas.error.propertyDescription" }],
  ])("refuses %#", (input, problem) => {
    expect(checkDraft(input)).toEqual(problem);
  });
});

describe("toPropertyInputs and toDraft", () => {
  it("send only what is set, trimmed", () => {
    expect(
      toPropertyInputs([
        property({ path: " plan ", required: true, allowedValues: "free, pro", description: " The plan " }),
        property({ path: "trial", type: "boolean", allowedValues: "ignored" }),
      ]),
    ).toEqual([
      { path: "plan", type: "string", required: true, allowed_values: ["free", "pro"], description: "The plan" },
      { path: "trial", type: "boolean", required: false },
    ]);
  });

  it("turn a stored property into a row and back", () => {
    const row = toDraft({ path: "seats", type: "integer", required: true, allowedValues: [1, 5], description: null });
    expect(row).toMatchObject({ path: "seats", allowedValues: "1, 5", description: "", seenTypes: [] });
    expect(toPropertyInputs([row])).toEqual([{ path: "seats", type: "integer", required: true, allowed_values: [1, 5] }]);
  });
});
