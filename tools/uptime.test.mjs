// node --test tools/uptime.test.mjs: the uptime check against a stand-in for a deployment whose backend can be stopped.

import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { createServer } from "node:http";
import { dirname, join } from "node:path";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import { check, report } from "./uptime.mjs";

// Like Caddy in front of the web app and the backend: with the backend stopped, /t/v1/events answers 502.
const deployment = { backend: true, web: true };
const server = createServer((request, response) => {
  if (request.url === "/login") response.writeHead(deployment.web ? 200 : 502);
  else if (request.url === "/t/v1/events" && request.method === "POST") response.writeHead(deployment.backend ? 400 : 502);
  else response.writeHead(404);
  response.end();
});
let origin;

before(async () => {
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  origin = `http://127.0.0.1:${server.address().port}`;
});
after(() => server.close());

const run = promisify(execFile);
const script = join(dirname(fileURLToPath(import.meta.url)), "uptime.mjs");

test("everything is up while the web app and the backend answer", async () => {
  Object.assign(deployment, { backend: true, web: true });
  const results = await check(`${origin}/`);
  assert.deepEqual(results.map((r) => [r.name, r.up, r.detail]), [
    ["Dashboard", true, "HTTP 200"],
    ["Tracking endpoint", true, "HTTP 400"],
  ]);
  const { stdout } = await run(process.execPath, [script, origin], { env: { ...process.env, GITHUB_STEP_SUMMARY: "" } });
  assert.match(stdout, /✅ Tracking endpoint/);
});

test("an uptime alert fires when the backend is stopped", async () => {
  Object.assign(deployment, { backend: false, web: true });
  const results = await check(origin);
  assert.deepEqual(results.map((r) => r.up), [true, false]);
  assert.match(report(results), /❌ Tracking endpoint \| .*\/t\/v1\/events \| HTTP 502/);
  await assert.rejects(run(process.execPath, [script, origin], { env: { ...process.env, GITHUB_STEP_SUMMARY: "" } }), (error) => {
    assert.equal(error.code, 1);
    assert.match(error.stdout, /❌ Tracking endpoint/);
    return true;
  });
});

test("the dashboard is down when the sign-in page fails", async () => {
  Object.assign(deployment, { backend: true, web: false });
  assert.deepEqual((await check(origin)).map((r) => r.up), [false, true]);
});

test("an unreachable server is down, not an error", async () => {
  const closed = createServer();
  await new Promise((resolve) => closed.listen(0, "127.0.0.1", resolve));
  const port = closed.address().port;
  await new Promise((resolve) => closed.close(resolve));
  const results = await check(`http://127.0.0.1:${port}`);
  assert.deepEqual(results.map((r) => r.up), [false, false]);
  assert.match(results[0].detail, /ECONNREFUSED/);
});
