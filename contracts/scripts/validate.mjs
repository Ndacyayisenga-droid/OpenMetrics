// Validates the contracts in this folder:
//   - both JSON Schemas compile in Ajv strict mode;
//   - every example in examples/tracking/valid passes the tracking protocol schema;
//   - every example in examples/tracking/invalid fails it, and its file name starts with
//     the reason code a server returns for it ("<reason_code>--<description>.json");
//   - every reason code named by an x-reason-code annotation has at least one invalid example;
//   - the reason-code catalogue is consistent, and the example responses validate and use
//     known codes with the catalogue's type, title and status.
// Exits with status 1 and lists every problem when anything fails.

import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020 from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { parse } from "yaml";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const readJson = (path) => JSON.parse(readFileSync(join(root, path), "utf8"));
const listJson = (dir) =>
  readdirSync(join(root, dir))
    .filter((f) => f.endsWith(".json"))
    .sort();

const problems = [];
const fail = (message) => problems.push(message);
let checks = 0;

// --- Schemas -------------------------------------------------------------------------------
// strictRequired is off: "then" requires "url", which is defined in the parent schema.
const ajv = new Ajv2020({ allErrors: true, strict: true, strictRequired: false, allowUnionTypes: true });
addFormats(ajv);
// Annotations for tooling and readers; they do not affect validation.
for (const keyword of ["x-reason-code", "x-limits", "x-version"]) ajv.addKeyword(keyword);

const problemSchema = readJson("problem-details.schema.json");
const trackingSchema = readJson("tracking-protocol.schema.json");
ajv.addSchema(problemSchema);
ajv.addSchema(trackingSchema);
const validateRequest = ajv.getSchema(trackingSchema.$id);
const validateProblem = ajv.getSchema(problemSchema.$id);
const validateAccepted = ajv.getSchema(`${trackingSchema.$id}#/$defs/AcceptedResponse`);

// --- Catalogue -----------------------------------------------------------------------------
const catalogue = parse(readFileSync(join(root, "reason-codes.yaml"), "utf8"));
const codes = new Map();
const codePattern = new RegExp(problemSchema.$defs.ReasonCode.pattern);
const fields = ["code", "scopes", "outcome", "status", "retry", "phase", "title", "meaning"];
for (const entry of catalogue.codes) {
  checks++;
  const at = `reason-codes.yaml ${entry.code}`;
  for (const field of fields) if (entry[field] === undefined) fail(`${at}: missing ${field}`);
  if (codes.has(entry.code)) fail(`${at}: duplicate code`);
  codes.set(entry.code, entry);
  if (!codePattern.test(entry.code)) fail(`${at}: code does not match ${codePattern}`);
  if (!entry.scopes?.every((s) => ["request", "event", "api", "field"].includes(s))) fail(`${at}: unknown scope`);
  if (!["reject_request", "reject_event", "warn"].includes(entry.outcome)) fail(`${at}: unknown outcome`);
  if (entry.scopes?.includes("event") !== (entry.outcome !== "reject_request")) fail(`${at}: scope and outcome disagree`);
  if (entry.outcome === "warn" && entry.status !== 202) fail(`${at}: warn codes use status 202`);
  if (entry.outcome === "reject_event" && entry.status !== 422) fail(`${at}: reject_event codes use status 422`);
  if (entry.outcome === "reject_request" && entry.status < 400) fail(`${at}: reject_request needs a 4xx or 5xx status`);
  if (entry.retry !== [429, 500, 503].includes(entry.status)) fail(`${at}: retry does not match status ${entry.status}`);
}

// --- Tracking request examples -------------------------------------------------------------
const describe = (errors) =>
  errors
    .slice(0, 3)
    .map((e) => `${e.instancePath || "/"} ${e.message}`)
    .join("; ");

for (const file of listJson("examples/tracking/valid")) {
  checks++;
  if (!validateRequest(readJson(`examples/tracking/valid/${file}`))) {
    fail(`valid/${file} is rejected: ${describe(validateRequest.errors)}`);
  }
}

const exampleCodes = new Set();
for (const file of listJson("examples/tracking/invalid")) {
  checks++;
  const code = file.split("--")[0];
  exampleCodes.add(code);
  const entry = codes.get(code);
  if (!file.includes("--")) fail(`invalid/${file}: name must be <reason_code>--<description>.json`);
  else if (!entry) fail(`invalid/${file}: ${code} is not in reason-codes.yaml`);
  else if (!entry.scopes.some((s) => s === "request" || s === "event")) fail(`invalid/${file}: ${code} is not a Tracking API code`);
  if (validateRequest(readJson(`examples/tracking/invalid/${file}`))) fail(`invalid/${file} is accepted by the schema`);
}

// Every code the schema can detect must be demonstrated by an invalid example.
const annotated = new Set();
(function collect(node) {
  if (Array.isArray(node)) node.forEach(collect);
  else if (node && typeof node === "object") {
    if (typeof node["x-reason-code"] === "string") annotated.add(node["x-reason-code"]);
    Object.values(node).forEach(collect);
  }
})(trackingSchema.$defs);
for (const code of annotated) {
  checks++;
  if (!codes.has(code)) fail(`tracking-protocol.schema.json: x-reason-code ${code} is not in reason-codes.yaml`);
  if (!exampleCodes.has(code)) fail(`no invalid example for ${code}`);
}
for (const [name, limit] of Object.entries(trackingSchema["x-limits"])) {
  checks++;
  if (!codes.has(limit.reason_code)) fail(`x-limits.${name}: ${limit.reason_code} is not in reason-codes.yaml`);
}

// --- Response examples ---------------------------------------------------------------------
const checkIssues = (file, list, outcome) =>
  (list ?? []).forEach((issue) => {
    const entry = codes.get(issue.code);
    if (!entry) fail(`responses/${file}: unknown code ${issue.code}`);
    else if (entry.outcome !== outcome) fail(`responses/${file}: ${issue.code} is not a ${outcome} code`);
  });

for (const file of listJson("examples/responses")) {
  checks++;
  const doc = readJson(`examples/responses/${file}`);
  if (!("code" in doc)) {
    if (!validateAccepted(doc)) fail(`responses/${file}: ${describe(validateAccepted.errors)}`);
    if (doc.accepted + (doc.rejected?.length ?? 0) < 1) fail(`responses/${file}: no events`);
    checkIssues(file, doc.rejected, "reject_event");
    checkIssues(file, doc.warnings, "warn");
    continue;
  }
  if (!validateProblem(doc)) fail(`responses/${file}: ${describe(validateProblem.errors)}`);
  const entry = codes.get(doc.code);
  if (!entry) {
    fail(`responses/${file}: unknown code ${doc.code}`);
    continue;
  }
  if (doc.type !== catalogue.type_base + doc.code) fail(`responses/${file}: type must be type_base + code`);
  if (doc.title !== entry.title) fail(`responses/${file}: title differs from the catalogue`);
  if (doc.status !== entry.status) fail(`responses/${file}: status differs from the catalogue`);
  if (entry.scopes.includes("event")) fail(`responses/${file}: event codes cannot be the top-level code`);
  for (const error of doc.errors ?? []) {
    const fieldEntry = codes.get(error.code);
    if (!fieldEntry || !fieldEntry.scopes.some((s) => s === "field" || s === "api")) {
      fail(`responses/${file}: ${error.code} is not a field code`);
    }
  }
  checkIssues(file, doc.rejected, "reject_event");
}

// --- Result --------------------------------------------------------------------------------
if (problems.length) {
  console.error(`Contract validation failed (${problems.length} problem(s)):`);
  for (const p of problems) console.error(`  - ${p}`);
  process.exit(1);
}
console.log(`Contracts OK: ${checks} checks, ${codes.size} reason codes.`);
