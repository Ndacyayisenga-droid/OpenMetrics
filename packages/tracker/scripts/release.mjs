// Released tracker builds (issue #76). Every build that a snippet may point at is kept in releases/, named by its
// content (om.<first 16 hex digits of its SHA-256>.js, and its debug build om.debug.<…>.js), and never changed or
// removed: snippets pin a release with Subresource Integrity, so a website keeps loading the exact file it was given,
// from the web app or the CDN in front of it. releases/latest.json names the release that new snippets get, and its
// debug build.
//
//   node scripts/release.mjs          builds both and adds them as a release, if they are new, and makes them latest
//   node scripts/release.mjs --check  builds both and fails unless they are the latest release (CI)

import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const releases = join(root, "releases");
const latestFile = join(releases, "latest.json");

/** The release file name and the Subresource Integrity value of a build; `prefix` is `om` or `om.debug`. */
export function describe(code, prefix = "om") {
  return {
    file: `${prefix}.${createHash("sha256").update(code).digest("hex").slice(0, 16)}.js`,
    integrity: `sha384-${createHash("sha384").update(code).digest("base64")}`,
  };
}

/** latest.json: the regular release, and under `debug` the debug build of the same source (T9). */
const sameRelease = (a, b) => a?.file === b.file && a.integrity === b.integrity;

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  execFileSync(process.execPath, [join(root, "scripts", "build.mjs")], { cwd: root, stdio: "inherit" });
  const code = readFileSync(join(root, "dist", "om.js"));
  const debugCode = readFileSync(join(root, "dist", "om.debug.js"));
  const build = { ...describe(code), debug: describe(debugCode, "om.debug") };
  const latest = existsSync(latestFile) ? JSON.parse(readFileSync(latestFile, "utf8")) : null;

  if (process.argv.includes("--check")) {
    if (!sameRelease(latest, build) || !sameRelease(latest?.debug, build.debug)) {
      console.error(
        `dist/om.js (${build.file}) and dist/om.debug.js (${build.debug.file}) are not the latest release ` +
          `(${latest?.file ?? "none"}, ${latest?.debug?.file ?? "none"}). ` +
          "Run `pnpm --filter @openmetrics/tracker release` and commit packages/tracker/releases/.",
      );
      process.exit(1);
    }
    console.log(`dist/om.js and dist/om.debug.js are the latest release, ${build.file} and ${build.debug.file}.`);
  } else {
    mkdirSync(releases, { recursive: true });
    for (const [release, bytes] of [[build, code], [build.debug, debugCode]]) {
      const target = join(releases, release.file);
      if (!existsSync(target)) writeFileSync(target, bytes);
    }
    writeFileSync(latestFile, JSON.stringify(build, null, 2) + "\n");
    console.log(`Latest release: ${build.file}, debug build ${build.debug.file}`);
  }
}
