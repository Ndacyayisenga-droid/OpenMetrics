// Builds the npm package's module (dist/lib/lib.js), the browser script (dist/om.js, a minified IIFE) and its debug
// build (dist/om.debug.js, T9), and fails when the script or its debug build is over its size budget (2 KB gzipped for
// the script, docs/ARCHITECTURE.md, feature T1) or the script contains debug code. Prints the measured sizes, which CI shows in the web job's build step.

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { gzipSync } from "node:zlib";
import { build } from "esbuild";

export const BUDGET_BYTES = 2048;

/** The debug build (T9) prints to the console and is loaded only while debugging, so it has a budget of its own. */
export const DEBUG_BUDGET_BYTES = 4096;

const root = join(dirname(fileURLToPath(import.meta.url)), "..");

/** Builds one variant: `DEBUG` is a constant, so esbuild drops the debug code from the regular build. */
async function bundle(file, debug, budget) {
  const outfile = join(root, "dist", file);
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
    // No "use strict" prologue (size budget): the script declares every variable and uses `this` only in the history
    // methods it wraps, which are called on history, so it runs the same in sloppy mode. Type checking still uses tsconfig.json's strict settings.
    tsconfigRaw: { compilerOptions: { alwaysStrict: false } },
    define: { DEBUG: String(debug) },
  });
  const code = readFileSync(outfile);
  const gzipped = gzipSync(code, { level: 9 }).length;
  console.log(`dist/${file}: ${code.length} bytes, ${gzipped} bytes gzipped (budget ${budget})`);
  return { code, report: { file: `dist/${file}`, bytes: code.length, gzipped_bytes: gzipped, budget_gzipped_bytes: budget } };
}

// The npm package's module (src/lib.ts): ES2017 for the bundlers of the websites that install it, not minified, with
// the debug code, which init({ debug: true }) switches on. Its types come from tsconfig.lib.json.
await build({
  entryPoints: [join(root, "src/lib.ts")],
  outfile: join(root, "dist/lib/lib.js"),
  bundle: true,
  format: "esm",
  platform: "browser",
  target: ["es2017"],
  legalComments: "none",
  logLevel: "warning",
  define: { DEBUG: "true" },
});

const regular = await bundle("om.js", false, BUDGET_BYTES);
const debug = await bundle("om.debug.js", true, DEBUG_BUDGET_BYTES);
writeFileSync(join(root, "dist/size.json"), JSON.stringify({ ...regular.report, debug: debug.report }, null, 2) + "\n");

let failed = false;
for (const { report } of [regular, debug]) {
  if (report.gzipped_bytes > report.budget_gzipped_bytes) {
    console.error(`${report.file} is ${report.gzipped_bytes - report.budget_gzipped_bytes} bytes over its size budget.`);
    failed = true;
  }
}
// The debug output must never reach websites through the regular build.
if (regular.code.includes("debug build") || regular.code.includes("sendBeacon; its answer")) {
  console.error("dist/om.js contains debug code: DEBUG was not replaced with false.");
  failed = true;
}
if (failed) process.exit(1);
