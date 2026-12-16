// Builds the browser script (dist/om.js, a minified IIFE) and fails when it is over the size
// budget of 2 KB gzipped (docs/ARCHITECTURE.md, feature T1). Prints the measured size, which
// CI shows in the web job's build step.

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { gzipSync } from "node:zlib";
import { build } from "esbuild";

export const BUDGET_BYTES = 2048;

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const outfile = join(root, "dist/om.js");

await build({
  entryPoints: [join(root, "src/index.ts")],
  outfile,
  bundle: true,
  minify: true,
  format: "iife",
  // Browsers that support fetch keepalive and sendBeacon.
  target: ["es2017"],
  legalComments: "none",
  logLevel: "warning",
});

const code = readFileSync(outfile);
const gzipped = gzipSync(code, { level: 9 }).length;
const report = { file: "dist/om.js", bytes: code.length, gzipped_bytes: gzipped, budget_gzipped_bytes: BUDGET_BYTES };
writeFileSync(join(root, "dist/size.json"), JSON.stringify(report, null, 2) + "\n");

console.log(`dist/om.js: ${code.length} bytes, ${gzipped} bytes gzipped (budget ${BUDGET_BYTES})`);
if (gzipped > BUDGET_BYTES) {
  console.error(`The tracker is ${gzipped - BUDGET_BYTES} bytes over its size budget.`);
  process.exit(1);
}
