// Builds the tracking script (packages/tracker) and copies it to public/om.js, so the web app serves it at /om.js
// until it moves to a CDN (#76). `pnpm build` and `pnpm dev` run it first; the snippets point at it through
// TRACKER_SCRIPT_URL's default (src/lib/tracking-snippet.ts).

import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const web = join(dirname(fileURLToPath(import.meta.url)), "..");
const tracker = join(web, "..", "..", "packages", "tracker");

execFileSync(process.execPath, [join(tracker, "scripts", "build.mjs")], { cwd: tracker, stdio: "inherit" });
mkdirSync(join(web, "public"), { recursive: true });
copyFileSync(join(tracker, "dist", "om.js"), join(web, "public", "om.js"));
