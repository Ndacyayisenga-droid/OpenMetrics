// Released tracker builds (issue #76). Every build that a snippet may point at is kept in releases/, named by its
// content (om.<first 16 hex digits of its SHA-256>.js), and never changed or removed: snippets pin a release with
// Subresource Integrity, so a website keeps loading the exact file it was given, from the web app or the CDN in front
// of it. releases/latest.json names the release that new snippets get.
//
//   node scripts/release.mjs          builds dist/om.js and adds it as a release, if it is new, and makes it latest
//   node scripts/release.mjs --check  builds dist/om.js and fails unless it is the latest release (CI)

import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const releases = join(root, "releases");
const latestFile = join(releases, "latest.json");

/** The release file name and the Subresource Integrity value of a build. */
export function describe(code) {
  return {
    file: `om.${createHash("sha256").update(code).digest("hex").slice(0, 16)}.js`,
    integrity: `sha384-${createHash("sha384").update(code).digest("base64")}`,
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  execFileSync(process.execPath, [join(root, "scripts", "build.mjs")], { cwd: root, stdio: "inherit" });
  const code = readFileSync(join(root, "dist", "om.js"));
  const build = describe(code);
  const latest = existsSync(latestFile) ? JSON.parse(readFileSync(latestFile, "utf8")) : null;

  if (process.argv.includes("--check")) {
    if (latest?.file !== build.file || latest.integrity !== build.integrity) {
      console.error(
        `dist/om.js (${build.file}) is not the latest release (${latest?.file ?? "none"}). ` +
          "Run `pnpm --filter @openmetrics/tracker release` and commit packages/tracker/releases/.",
      );
      process.exit(1);
    }
    console.log(`dist/om.js is the latest release, ${build.file}.`);
  } else {
    mkdirSync(releases, { recursive: true });
    const target = join(releases, build.file);
    if (!existsSync(target)) writeFileSync(target, code);
    writeFileSync(latestFile, JSON.stringify(build, null, 2) + "\n");
    console.log(`Latest release: ${build.file}`);
  }
}
