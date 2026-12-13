// Generates src/generated/schema.ts from contracts/openapi.yaml with openapi-typescript.
//
//   node scripts/generate.mjs          writes the file
//   node scripts/generate.mjs --check  used by `build`: on CI (CI=true) fails if the committed
//                                      file is stale; locally it updates the file instead, so
//                                      changing the contract and rebuilding updates the types
//
// The generated file is committed so that API changes show up in pull request diffs.

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import openapiTS, { astToString } from "openapi-typescript";

const packageRoot = join(dirname(fileURLToPath(import.meta.url)), "..");
const repoRoot = join(packageRoot, "..", "..");
const contract = join(repoRoot, "contracts", "openapi.yaml");
const output = join(packageRoot, "src", "generated", "schema.ts");
const shown = (path) => relative(repoRoot, path);

const header = `// This file is generated from ${shown(contract)} by packages/api-client/scripts/generate.mjs.
// Do not edit it by hand. Run \`pnpm --filter @openmetrics/api-client generate\` after changing the contract.

`;

const ast = await openapiTS(pathToFileURL(contract));
const generated = header + astToString(ast);

let current = null;
try {
  current = readFileSync(output, "utf8");
} catch {
  // Not generated yet.
}

const check = process.argv.includes("--check");
const ci = Boolean(process.env.CI) && process.env.CI !== "false";

if (current === generated) {
  if (!check) console.log(`${shown(output)} is up to date.`);
} else if (check && ci) {
  console.error(
    `${shown(output)} is stale: it does not match ${shown(contract)}.\n` +
      "Run `pnpm --filter @openmetrics/api-client generate` and commit the result.",
  );
  process.exit(1);
} else {
  writeFileSync(output, generated);
  console.log(`Generated ${shown(output)} from ${shown(contract)}.`);
}
