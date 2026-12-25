// Generates code from contracts/openapi.yaml:
//   - src/generated/schema.ts: TypeScript types, with openapi-typescript;
//   - src/generated/examples.ts: every operation's method, path, success status and the
//     example responses of the contract, typed against schema.ts (mock servers and tests use them).
//
//   node scripts/generate.mjs          writes the files
//   node scripts/generate.mjs --check  used by `build`: on CI (CI=true) fails if a committed
//                                      file is stale; locally it updates the files instead, so
//                                      changing the contract and rebuilding updates them
//
// The generated files are committed so that API changes show up in pull request diffs.

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import openapiTS, { astToString } from "openapi-typescript";
import { parse } from "yaml";

const packageRoot = join(dirname(fileURLToPath(import.meta.url)), "..");
const repoRoot = join(packageRoot, "..", "..");
const contract = join(repoRoot, "contracts", "openapi.yaml");
const shown = (path) => relative(repoRoot, path);

const header = `// This file is generated from ${shown(contract)} by packages/api-client/scripts/generate.mjs.
// Do not edit it by hand. Run \`pnpm --filter @openmetrics/api-client generate\` after changing the contract.

`;

// --- schema.ts -----------------------------------------------------------------------------
const schema = header + astToString(await openapiTS(pathToFileURL(contract)));

// --- examples.ts ---------------------------------------------------------------------------
const api = parse(readFileSync(contract, "utf8"));
const resolve = (node) => {
  if (!node?.$ref?.startsWith("#/")) return node;
  const target = node.$ref
    .slice(2)
    .split("/")
    .reduce((n, key) => n?.[key.replaceAll("~1", "/").replaceAll("~0", "~")], api);
  return resolve(target);
};
const literal = (value, indent) => JSON.stringify(value, null, 2).replaceAll("\n", `\n${" ".repeat(indent)}`);

const entries = [];
const bodyTypes = [];
for (const [path, item] of Object.entries(api.paths)) {
  for (const method of ["get", "put", "post", "patch", "delete"]) {
    const op = item[method];
    if (!op) continue;
    const [status, ref] = Object.entries(op.responses).find(([code]) => code.startsWith("2"));
    const media = resolve(ref).content?.["application/json"];
    const examples = Object.entries(media?.examples ?? {}).map(([name, ex]) => [name, resolve(ex).value]);
    if (media && "example" in media) examples.push(["example", media.example]);
    if (media && !examples.length) throw new Error(`${op.operationId}: the ${status} response has no example`);

    const lines = [
      `  ${op.operationId}: {`,
      `    method: "${method}",`,
      `    path: "${path}",`,
      `    status: ${status},`,
      `    apiKey: ${(op.security ?? api.security ?? []).some((requirement) => "apiKey" in requirement)},`,
    ];
    if (media) {
      lines.push("    examples: {");
      for (const [name, value] of examples) {
        lines.push(`      ${JSON.stringify(name)}: ${literal(value, 6)} satisfies JsonBody<"${op.operationId}", ${status}>,`);
      }
      lines.push("    },");
    }
    lines.push("  },");
    entries.push(lines.join("\n"));
    bodyTypes.push(`  ${op.operationId}: ${media ? `JsonBody<"${op.operationId}", ${status}>` : "never"};`);
  }
}

const examples = `${header}import type { operations } from "./schema";

/** The JSON body of an operation's response with the given status. */
export type JsonBody<Op extends keyof operations, Status extends keyof operations[Op]["responses"]> =
  operations[Op]["responses"][Status] extends { content: { "application/json": infer Body } } ? Body : never;

/**
 * Every operation of the contract with its method, path (OpenAPI template, for example
 * \`/api/v1/sites/{site_id}\`), success status, whether secret API keys may call it (the
 * \`apiKey\` security scheme) and the example bodies of that response, keyed by example name.
 * Operations without a response body (for example \`204\`) have no \`examples\`.
 */
export const operationExamples = {
${entries.join("\n")}
} as const;

/** The success body of every operation; \`never\` for operations without a body. */
export type OperationSuccessBody = {
${bodyTypes.join("\n")}
};
`;

// --- Write or check ------------------------------------------------------------------------
const outputs = [
  [join(packageRoot, "src", "generated", "schema.ts"), schema],
  [join(packageRoot, "src", "generated", "examples.ts"), examples],
];
const check = process.argv.includes("--check");
const ci = Boolean(process.env.CI) && process.env.CI !== "false";

let stale = false;
for (const [output, generated] of outputs) {
  let current = null;
  try {
    current = readFileSync(output, "utf8");
  } catch {
    // Not generated yet.
  }
  if (current === generated) {
    if (!check) console.log(`${shown(output)} is up to date.`);
  } else if (check && ci) {
    console.error(`${shown(output)} is stale: it does not match ${shown(contract)}.`);
    stale = true;
  } else {
    writeFileSync(output, generated);
    console.log(`Generated ${shown(output)} from ${shown(contract)}.`);
  }
}
if (stale) {
  console.error("Run `pnpm --filter @openmetrics/api-client generate` and commit the result.");
  process.exit(1);
}
