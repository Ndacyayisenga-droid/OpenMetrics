#!/usr/bin/env node
import { readFileSync } from "node:fs";
import { main } from "./main.js";

// The openmetrics command: runs main with the process's arguments, environment and standard streams.

const { version } = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")) as {
  version: string;
};

process.exitCode = await main(process.argv.slice(2), {
  env: process.env,
  out: (text) => process.stdout.write(`${text}\n`),
  err: (text) => process.stderr.write(`${text}\n`),
  version,
});
