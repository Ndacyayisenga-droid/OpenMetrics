// Unit tests of generate-events.mjs: node --test tools/benchmark/generate-events.test.mjs
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { insertEvents, siteId, SITES } from "./ordering-key.mjs";

const script = join(dirname(fileURLToPath(import.meta.url)), "generate-events.mjs");
const run = (...args) => JSON.parse(execFileSync("node", [script, ...args], { encoding: "utf8" }));

test("prints one insert into events per site, and the measured sites", () => {
  const output = run("--scale=0.01", "--today=2026-12-24");

  assert.equal(output.today, "2026-12-24");
  assert.deepEqual(output.sites, { large: siteId("large"), medium: siteId("medium"), small: siteId("small") });
  assert.equal(output.statements.length, SITES.reduce((sum, site) => sum + site.count, 0));
  assert.equal(output.statements[0], insertEvents("events", SITES[0], 0, 0.01, "2026-12-24"));
  assert.equal(output.statements.at(-1), insertEvents("events", SITES.at(-1), 199, 0.01, "2026-12-24"));
});

test("defaults to the full scale and today in UTC", () => {
  const output = run();

  assert.equal(output.today, new Date().toISOString().slice(0, 10));
  assert.equal(output.statements[0], insertEvents("events", SITES[0], 0, 1, output.today));
});

test("refuses a scale that is not positive and a date that is not one", () => {
  for (const args of [["--scale=0"], ["--scale=x"], ["--today=24.12.2026"]]) {
    const result = spawnSync("node", [script, ...args], { encoding: "utf8" });
    assert.equal(result.status, 1, args.join(" "));
    assert.match(result.stderr, /--scale must be positive/);
  }
});
