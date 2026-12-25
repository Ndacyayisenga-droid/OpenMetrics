// Builds the tracking script (packages/tracker) and puts it where the web app serves it (issue #76):
// - public/s/: every released build (packages/tracker/releases), at /s/om.<hash>.js, and its debug build at
//   /s/om.debug.<hash>.js. Snippets point at the latest
//   release with its integrity hash (src/lib/tracking-snippet.ts), and next.config.ts lets browsers and the CDN in
//   front of the app cache these files for a year, because a release never changes.
// - public/om.js: the current build, for pages that load the script without a pinned release, cached briefly.
// `pnpm build` and `pnpm dev` run it first.

import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, readdirSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const web = join(dirname(fileURLToPath(import.meta.url)), "..");
const tracker = join(web, "..", "..", "packages", "tracker");
const releases = join(tracker, "releases");
const served = join(web, "public", "s");

execFileSync(process.execPath, [join(tracker, "scripts", "build.mjs")], { cwd: tracker, stdio: "inherit" });
mkdirSync(join(web, "public"), { recursive: true });
copyFileSync(join(tracker, "dist", "om.js"), join(web, "public", "om.js"));

rmSync(served, { recursive: true, force: true });
mkdirSync(served);
for (const file of readdirSync(releases).filter((name) => /^om\.(debug\.)?[0-9a-f]{16}\.js$/.test(name))) {
  copyFileSync(join(releases, file), join(served, file));
}
