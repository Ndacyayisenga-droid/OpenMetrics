// node --test tools/geoip-update.test.mjs: the monthly DB-IP update against stand-in downloads.

import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { gzipSync } from "node:zlib";
import { pinned, problem, update } from "./geoip-update.mjs";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const OLD_SHA = "a".repeat(64);
const DOCKERFILE = `FROM alpine AS geoip\nARG DBIP_RELEASE=2026-11\nARG DBIP_SHA256=${OLD_SHA}\nADD x y\n`;

/** A stand-in MaxMind DB: 1 MB of data, then the metadata marker and a database type. */
function database(type = "DBIP-Country-Lite") {
  return gzipSync(
    Buffer.concat([
      Buffer.alloc(1_100_000, 7),
      Buffer.from(
        "\xab\xcd\xefMaxMind.com\xe9[binary_format_major_version\xa1\x02Mdatabase_typeQ",
        "latin1",
      ),
      Buffer.from(type),
    ]),
  );
}

function dockerfile() {
  const path = join(mkdtempSync(join(tmpdir(), "geoip-")), "Dockerfile");
  writeFileSync(path, DOCKERFILE);
  return path;
}

/** A fetch that serves `files` by URL and answers 404 for anything else; records the URLs asked for. */
function server(files) {
  const asked = [];
  const get = async (url) => {
    asked.push(url);
    const body = files[url];
    if (body === undefined) return new Response(null, { status: 404 });
    if (typeof body === "number") return new Response(null, { status: body });
    return new Response(body);
  };
  return { get, asked };
}

const url = (release) =>
  `https://download.db-ip.com/free/dbip-country-lite-${release}.mmdb.gz`;

test("reads the release and checksum the backend's Dockerfile pins", () => {
  const { release, sha256 } = pinned(
    readFileSync(join(root, "services", "backend", "Dockerfile"), "utf8"),
  );
  assert.match(release, /^\d{4}-\d{2}$/);
  assert.match(sha256, /^[0-9a-f]{64}$/);
});

test("pins a newer release with the checksum of its .mmdb.gz", async () => {
  const path = dockerfile();
  const file = database();
  const result = await update(path, "2026-12", {
    fetch: server({ [url("2026-12")]: file }).get,
  });
  assert.equal(result.updated, true);
  assert.equal(result.release, "2026-12");
  const sha = createHash("sha256").update(file).digest("hex");
  assert.equal(
    readFileSync(path, "utf8"),
    `FROM alpine AS geoip\nARG DBIP_RELEASE=2026-12\nARG DBIP_SHA256=${sha}\nADD x y\n`,
  );
});

test("changes nothing and downloads nothing when that release or a newer one is pinned", async () => {
  for (const release of ["2026-11", "2026-10"]) {
    const path = dockerfile();
    const { get, asked } = server({});
    const result = await update(path, release, { fetch: get });
    assert.equal(result.updated, false, release);
    assert.deepEqual(asked, [], release);
    assert.equal(readFileSync(path, "utf8"), DOCKERFILE, release);
  }
});

test("changes nothing when DB-IP has not published the release yet", async () => {
  const path = dockerfile();
  const result = await update(path, "2026-12", { fetch: server({}).get });
  assert.equal(result.updated, false);
  assert.match(result.message, /not published 2026-12/);
  assert.equal(readFileSync(path, "utf8"), DOCKERFILE);
});

for (const [label, body, reason] of [
  ["an HTML page", Buffer.from("<html>maintenance</html>"), /not a gzip file/],
  ["a small file", gzipSync(Buffer.from("tiny")), /only 4 bytes/],
  [
    "a file that is not a MaxMind DB",
    gzipSync(Buffer.alloc(1_100_000, 1)),
    /not a MaxMind DB/,
  ],
  ["a city database", database("DBIP-City-Lite"), /not DBIP-Country-Lite/],
  ["a server error", 503, /answered 503/],
]) {
  test(`refuses ${label} and keeps the Dockerfile`, async () => {
    const path = dockerfile();
    await assert.rejects(
      update(path, "2026-12", {
        fetch: server({ [url("2026-12")]: body }).get,
      }),
      reason,
    );
    assert.equal(readFileSync(path, "utf8"), DOCKERFILE);
  });
}

test("refuses a release that is not YYYY-MM", async () => {
  await assert.rejects(
    update(dockerfile(), "2026-12/../x", { fetch: server({}).get }),
    /not a release/,
  );
});
