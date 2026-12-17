#!/usr/bin/env node
// `pnpm geoip:download`: downloads the DB-IP country database that the backend's Docker image pins, for
// local runs, into services/backend/geoip/dbip-country-lite.mmdb (ignored by git).
//
// The release and the SHA-256 of the .mmdb.gz are read from services/backend/Dockerfile (DBIP_RELEASE,
// DBIP_SHA256), so local runs and the image use the same file. The download is refused if its checksum
// differs. `pnpm dev:all` passes the file to the backend when it exists; without it, events have no country.
//
// DB-IP Country Lite is licensed under CC BY 4.0 (https://db-ip.com/db/lite.php): pages that show country
// data link to https://db-ip.com. No dependencies: Node.js built-ins only.

import { createHash } from "node:crypto";
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { gunzipSync } from "node:zlib";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const dockerfile = readFileSync(join(root, "services", "backend", "Dockerfile"), "utf8");
const argument = (name, pattern) => {
  const value = dockerfile.match(new RegExp(`^ARG ${name}=(\\S+)$`, "m"))?.[1];
  if (!value || !pattern.test(value)) {
    console.error(`✖ ARG ${name} is missing from services/backend/Dockerfile or is not valid.`);
    process.exit(1);
  }
  return value;
};
const release = argument("DBIP_RELEASE", /^\d{4}-\d{2}$/);
const sha256 = argument("DBIP_SHA256", /^[0-9a-f]{64}$/);

const url = `https://download.db-ip.com/free/dbip-country-lite-${release}.mmdb.gz`;
const directory = join(root, "services", "backend", "geoip");
const target = join(directory, "dbip-country-lite.mmdb");

console.log(`Downloading DB-IP Country Lite ${release}…`);
const response = await fetch(url);
if (!response.ok) {
  console.error(`✖ ${url} answered ${response.status}.`);
  process.exit(1);
}
const compressed = Buffer.from(await response.arrayBuffer());
const actual = createHash("sha256").update(compressed).digest("hex");
if (actual !== sha256) {
  console.error(`✖ Checksum mismatch: expected ${sha256}, got ${actual}.`);
  process.exit(1);
}

mkdirSync(directory, { recursive: true });
writeFileSync(`${target}.tmp`, gunzipSync(compressed));
renameSync(`${target}.tmp`, target);
console.log(`✔ ${target}`);
console.log("  IP geolocation by DB-IP (https://db-ip.com), CC BY 4.0.");
