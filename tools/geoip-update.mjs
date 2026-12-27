#!/usr/bin/env node
// `node tools/geoip-update.mjs [YYYY-MM]`: moves the DB-IP country database that the backend's Docker image pins
// (services/backend/Dockerfile, DBIP_RELEASE and DBIP_SHA256) to a newer monthly release, by default the current
// month in UTC. Run each month by .github/workflows/geoip-update.yml, which opens a pull request with the change
// (issues.md entry 20).
//
// The release is downloaded and checked before the Dockerfile changes: it must unpack, be a MaxMind DB of the type
// DBIP-Country-Lite and be larger than 1 MB. The checksum written is that of the .mmdb.gz, which the image's ADD
// verifies. Exits 0 without a change when the Dockerfile already pins that release or a newer one, or when DB-IP has
// not published it yet. Writes `updated` and `release` to $GITHUB_OUTPUT when set. Node.js built-ins only.

import { createHash } from "node:crypto";
import { appendFileSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { gunzipSync } from "node:zlib";

const RELEASE = /^\d{4}-\d{2}$/;
const METADATA_MARKER = Buffer.from("\xab\xcd\xefMaxMind.com", "latin1");
const MIN_BYTES = 1_000_000;

/** The release (YYYY-MM) and checksum the Dockerfile pins. */
export function pinned(dockerfile) {
  const release = dockerfile.match(/^ARG DBIP_RELEASE=(\S+)$/m)?.[1];
  const sha256 = dockerfile.match(/^ARG DBIP_SHA256=(\S+)$/m)?.[1];
  if (
    !release ||
    !RELEASE.test(release) ||
    !sha256 ||
    !/^[0-9a-f]{64}$/.test(sha256)
  ) {
    throw new Error(
      "ARG DBIP_RELEASE or DBIP_SHA256 is missing from services/backend/Dockerfile or is not valid.",
    );
  }
  return { release, sha256 };
}

/** The Dockerfile with the release and checksum replaced. */
export function repin(dockerfile, release, sha256) {
  return dockerfile
    .replace(/^ARG DBIP_RELEASE=\S+$/m, `ARG DBIP_RELEASE=${release}`)
    .replace(/^ARG DBIP_SHA256=\S+$/m, `ARG DBIP_SHA256=${sha256}`);
}

/** Why a downloaded .mmdb.gz is not a DB-IP country database, or null when it is one. */
export function problem(gzipped) {
  let database;
  try {
    database = gunzipSync(gzipped);
  } catch {
    return "it is not a gzip file";
  }
  if (database.length < MIN_BYTES) return `it is only ${database.length} bytes`;
  const metadata = database.lastIndexOf(METADATA_MARKER);
  if (metadata < 0) return "it is not a MaxMind DB";
  const type = database.subarray(metadata).indexOf("database_type");
  if (
    type < 0 ||
    !database
      .subarray(metadata + type, metadata + type + 40)
      .includes("DBIP-Country-Lite")
  ) {
    return "its database type is not DBIP-Country-Lite";
  }
  return null;
}

/**
 * Updates `dockerfile` (a path) to `release`.
 *
 * @returns {{ updated: boolean, release: string, message: string }}
 */
export async function update(
  dockerfilePath,
  release,
  { fetch: get = fetch, base = "https://download.db-ip.com" } = {},
) {
  if (!RELEASE.test(release))
    throw new Error(`${release} is not a release (YYYY-MM).`);
  const dockerfile = readFileSync(dockerfilePath, "utf8");
  const current = pinned(dockerfile);
  if (current.release >= release) {
    return {
      updated: false,
      release: current.release,
      message: `The image already pins ${current.release}.`,
    };
  }
  const url = `${base}/free/dbip-country-lite-${release}.mmdb.gz`;
  const response = await get(url);
  if (response.status === 404) {
    return {
      updated: false,
      release: current.release,
      message: `DB-IP has not published ${release} yet.`,
    };
  }
  if (!response.ok) throw new Error(`${url} answered ${response.status}.`);
  const gzipped = Buffer.from(await response.arrayBuffer());
  const why = problem(gzipped);
  if (why) throw new Error(`The download of ${release} is refused: ${why}.`);
  const sha256 = createHash("sha256").update(gzipped).digest("hex");
  writeFileSync(dockerfilePath, repin(dockerfile, release, sha256));
  return {
    updated: true,
    release,
    message: `The image now pins ${release} (SHA-256 ${sha256}).`,
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const root = join(dirname(fileURLToPath(import.meta.url)), "..");
  const release = process.argv[2] ?? new Date().toISOString().slice(0, 7);
  try {
    const result = await update(
      join(root, "services", "backend", "Dockerfile"),
      release,
    );
    console.log(result.message);
    if (process.env.GITHUB_OUTPUT) {
      appendFileSync(
        process.env.GITHUB_OUTPUT,
        `updated=${result.updated}\nrelease=${result.release}\n`,
      );
    }
  } catch (error) {
    console.error(`✖ ${error.message}`);
    process.exit(1);
  }
}
