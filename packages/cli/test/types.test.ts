import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import { afterAll, describe, expect, it } from "vitest";
import type { EventSchema, PropertyDefinition } from "../src/schemas.js";
import { generateTypes } from "../src/types.js";

const SITE = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

function rule(
  path: string,
  type: PropertyDefinition["type"],
  required: boolean,
  allowed: (string | number)[] | null = null,
  description: string | null = null,
): PropertyDefinition {
  return { path, type, required, allowed_values: allowed, description };
}

const SCHEMAS: EventSchema[] = [
  {
    event_name: "signup",
    version: 1,
    description: null,
    properties: [rule("referral", "string", false)],
    created_at: "2026-12-26T10:00:00Z",
  },
  {
    event_name: "checkout.completed",
    version: 3,
    description: "A finished checkout. */ not the end of the comment",
    properties: [
      rule("plan", "string", true, ["free", "pro"], "The plan bought."),
      rule("seats", "integer", false),
      rule("cart.total", "decimal", true),
      rule("cart.items.count", "integer", false),
      rule("tags", "string[]", false, ["gift"]),
      rule("sizes", "integer[]", false, [1, 2]),
      rule("prices", "decimal[]", false),
      rule("flags", "boolean[]", false),
      rule("gift", "boolean", false),
      rule("rate", "decimal", false, [0.1, 1.5]),
    ],
    created_at: "2026-12-26T10:00:00Z",
  },
  { event_name: "app:opened", version: 1, description: null, properties: [], created_at: "2026-12-26T10:00:00Z" },
];

describe("generateTypes", () => {
  const source = generateTypes(SCHEMAS, SITE);

  it("names the site and says not to edit", () => {
    expect(source).toContain(`from the event schemas of site ${SITE}. Do not edit`);
  });

  it("writes one property type per event name, sorted, with nested objects for dotted paths", () => {
    expect(source).toContain(`export interface OpenMetricsEvents {
  "app:opened": Record<string, never>;
  /** A finished checkout. *\\/ not the end of the comment */
  "checkout.completed": {
    cart: {
      items?: {
        count?: number;
      };
      total: number;
    };
    flags?: boolean[];
    gift?: boolean;
    /** The plan bought. */
    plan: "free" | "pro";
    prices?: number[];
    rate?: 0.1 | 1.5;
    seats?: number;
    sizes?: (1 | 2)[];
    tags?: "gift"[];
  };
  signup: {
    referral?: string;
  };
}`);
  });

  it("lists the schema versions", () => {
    expect(source).toContain(`export const schemaVersions = {
  "app:opened": 1,
  "checkout.completed": 3,
  signup: 1,
} as const;`);
  });

  it("writes a module without events for a site without schemas", () => {
    expect(generateTypes([], SITE)).toContain("export interface OpenMetricsEvents {\n\n}");
  });
});

describe("generated types in a project", { timeout: 60_000 }, () => {
  // The acceptance criterion of #126: the generated types compile in a sample project, with the SDKs' own types.
  const project = mkdtempSync(join(import.meta.dirname, "../.types-test-"));
  afterAll(() => rmSync(project, { recursive: true, force: true }));

  /** Compiles the generated module and a sample: NodeNext as servers use it, Bundler as browser apps do. */
  function compile(
    sample: string,
    schemas: EventSchema[] = SCHEMAS,
    resolution: "NodeNext" | "Bundler" = "NodeNext",
  ): string {
    writeFileSync(join(project, "events.ts"), generateTypes(schemas, SITE));
    writeFileSync(join(project, "sample.ts"), sample);
    writeFileSync(
      join(project, "tsconfig.json"),
      JSON.stringify({
        compilerOptions: {
          target: "ES2022",
          module: resolution == "NodeNext" ? "NodeNext" : "ESNext",
          moduleResolution: resolution,
          strict: true,
          exactOptionalPropertyTypes: true,
          noUncheckedIndexedAccess: true,
          noEmit: true,
          skipLibCheck: false,
          lib: ["ES2022", "DOM"],
          types: [],
        },
        files: ["events.ts", "sample.ts"],
      }),
    );
    // TypeScript 7 exports only its package.json and API entry points, so find the compiler next to package.json.
    const tsc = join(dirname(createRequire(import.meta.url).resolve("typescript/package.json")), "bin", "tsc");
    try {
      execFileSync(process.execPath, [tsc, "-p", project], { encoding: "utf8" });
      return "";
    } catch (error) {
      return String((error as { stdout?: string }).stdout);
    }
  }

  it("compiles with strict settings and types the track method of the Node.js SDK", () => {
    const errors = compile(`import { OpenMetrics } from "@openmetrics/node";
import { schemaVersions, typedTrack, type OpenMetricsEventName, type OpenMetricsEvents } from "./events.js";

const client = new OpenMetrics({ apiKey: "om_sk_x", trackingKey: "om_pk_x", api: "https://api.example.com" });
const serverTrack = typedTrack(client.track.bind(client));
const id: string = serverTrack("checkout.completed", { plan: "pro", cart: { total: 49.9, items: { count: 2 } }, sizes: [1, 2] }, {
  schemaVersion: schemaVersions["checkout.completed"],
  visitor: { ip: "203.0.113.7" },
});
serverTrack("signup");
serverTrack("signup", { referral: "newsletter" });
serverTrack("app:opened", {});

// The generated properties are properties of the SDK.
const properties: OpenMetricsEvents["checkout.completed"] = { plan: "free", cart: { total: 1 } };
client.track("checkout.completed", properties);

const names: OpenMetricsEventName[] = ["signup", "checkout.completed", "app:opened"];

// @ts-expect-error an event without a schema
serverTrack("signin");
// @ts-expect-error a value that is not allowed
serverTrack("checkout.completed", { plan: "gold", cart: { total: 1 } });
// @ts-expect-error a missing required property
serverTrack("checkout.completed", { plan: "pro" });
// @ts-expect-error a missing required nested property
serverTrack("checkout.completed", { plan: "pro", cart: {} });
// @ts-expect-error the properties of an event that requires some
serverTrack("checkout.completed");
// @ts-expect-error a wrong type
serverTrack("signup", { referral: 1 });
// @ts-expect-error a property the schema does not declare
serverTrack("signup", { campaign: "x" });
// @ts-expect-error an element that is not allowed
serverTrack("checkout.completed", { plan: "pro", cart: { total: 1 }, sizes: [3] });
// @ts-expect-error an option the SDK does not have
serverTrack("signup", {}, { environment: "prod" });

export { id, names };
`);
    expect(errors).toBe("");
  });

  // The tracker's declarations must import each other with file extensions, or NodeNext projects lose its types.
  const BROWSER_SAMPLE = `import { track } from "@openmetrics/tracker";
import { typedTrack, type OpenMetricsEvents } from "./events.js";

const browserTrack = typedTrack(track);
const sent: boolean = browserTrack("signup", undefined, { revenue: { amount: "1", currency: "EUR" } });
browserTrack("checkout.completed", { plan: "pro", cart: { total: 1 } });

// The generated properties are properties of the tracker.
const properties: OpenMetricsEvents["checkout.completed"] = { plan: "free", cart: { total: 1 } };
track("checkout.completed", properties);

// @ts-expect-error an event without a schema
browserTrack("signin");
// @ts-expect-error a value that is not allowed
browserTrack("checkout.completed", { plan: "gold", cart: { total: 1 } });
// @ts-expect-error options of the server SDK
browserTrack("signup", {}, { visitor: { ip: "203.0.113.7" } });

export { sent };
`;

  it.each(["Bundler", "NodeNext"] as const)(
    "compiles with strict settings and types track of the browser tracker (%s resolution)",
    (resolution) => {
      expect(compile(BROWSER_SAMPLE, SCHEMAS, resolution)).toBe("");
    },
  );

  it("compiles for a site without schemas", () => {
    expect(
      compile(
        `import { typedTrack, schemaVersions } from "./events.js";
const track = typedTrack((name: string, properties?: Record<string, unknown>) => name + JSON.stringify(properties));
// @ts-expect-error no event has a schema
track("signup");
export { track, schemaVersions };
`,
        [],
      ),
    ).toBe("");
  });

  it("fails to compile a call that breaks the schema", () => {
    expect(
      compile(`import { OpenMetrics } from "@openmetrics/node";
import { typedTrack } from "./events.js";
const client = new OpenMetrics({ apiKey: "om_sk_x", trackingKey: "om_pk_x", api: "https://api.example.com" });
typedTrack(client.track.bind(client))("checkout.completed", { plan: "gold", cart: { total: 1 } });
`),
    ).toContain("error TS2322");
  });
});
