// Validates the contracts in this folder:
//   - both JSON Schemas compile in Ajv strict mode;
//   - every example in examples/tracking/valid passes the tracking protocol schema;
//   - every example in examples/tracking/invalid fails it, and its file name starts with
//     the reason code a server returns for it ("<reason_code>--<description>.json");
//   - every reason code named by an x-reason-code annotation has at least one invalid example;
//   - the reason-code catalogue is consistent, and the example responses validate and use
//     known codes with the catalogue's type, title and status;
//   - every example in openapi.yaml validates against its schema, error examples match the
//     catalogue, and every operation documents auth, error responses and examples;
//   - metric names in openapi.yaml are metrics of docs/metrics.md.
// Exits with status 1 and lists every problem when anything fails.

import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import Ajv2020 from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { parse } from "yaml";
import { apiReference, REFERENCE } from "./api-reference.mjs";
import { PAGE, problemsPage } from "./problems-page.mjs";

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
  // 429, 500 and 503 can always be retried; otherwise only a 409 whose cause passes by itself
  // (idempotency_key_in_use: the first request finishes).
  const alwaysRetry = [429, 500, 503].includes(entry.status);
  if (entry.retry !== alwaysRetry && !(entry.retry && entry.status === 409)) fail(`${at}: retry does not match status ${entry.status}`);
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
  checkProblem(`responses/${file}`, doc);
  checkIssues(file, doc.rejected, "reject_event");
}

// A problem-details body must validate and match the catalogue entry of its code.
function checkProblem(at, doc) {
  if (!validateProblem(doc)) fail(`${at}: ${describe(validateProblem.errors)}`);
  const entry = codes.get(doc.code);
  if (!entry) return fail(`${at}: unknown code ${doc.code}`);
  if (doc.type !== catalogue.type_base + doc.code) fail(`${at}: type must be type_base + code`);
  if (doc.title !== entry.title) fail(`${at}: title differs from the catalogue`);
  if (doc.status !== entry.status) fail(`${at}: status differs from the catalogue`);
  if (entry.scopes.includes("event")) fail(`${at}: event codes cannot be the top-level code`);
  for (const error of doc.errors ?? []) {
    const fieldEntry = codes.get(error.code);
    if (!fieldEntry || !fieldEntry.scopes.some((s) => s === "field" || s === "api")) {
      fail(`${at}: ${error.code} is not a field code`);
    }
  }
  return entry;
}

// --- OpenAPI -------------------------------------------------------------------------------
// OpenAPI 3.1 schemas are JSON Schema 2020-12, so Ajv validates every example against its
// schema. Component schemas are registered under one $id; refs to the JSON Schema files in
// this folder resolve against the same base URI as their own $id.
const api = parse(readFileSync(join(root, "openapi.yaml"), "utf8"));
const schemaBase = new URL(".", problemSchema.$id).href;
const componentsId = `${schemaBase}openapi-components.json`;
const pointer = (doc, ref) =>
  ref
    .slice(2)
    .split("/")
    .reduce((node, key) => node?.[key.replaceAll("~1", "/").replaceAll("~0", "~")], doc);
const absolutize = (node) => {
  if (Array.isArray(node)) return node.map(absolutize);
  if (!node || typeof node !== "object") return node;
  const out = {};
  for (const [key, value] of Object.entries(node)) {
    if (key === "$ref" && typeof value === "string") {
      out.$ref = value.startsWith("#/components/schemas/")
        ? `${componentsId}#/$defs/${value.slice("#/components/schemas/".length)}`
        : new URL(value, schemaBase).href;
    } else out[key] = absolutize(value);
  }
  return out;
};
// A $ref outside schemas points into this document's components.
const deref = (node) => (node?.$ref?.startsWith("#/") ? deref(pointer(api, node.$ref)) : node);

checks++;
if (!/^3\.1\./.test(api.openapi)) fail(`openapi.yaml: expected OpenAPI 3.1, found ${api.openapi}`);
try {
  ajv.addSchema({ $id: componentsId, $defs: absolutize(api.components?.schemas ?? {}) });
} catch (error) {
  fail(`openapi.yaml: component schemas do not compile: ${error.message}`);
}

const compiled = new Map();
const validatorFor = (schema) => {
  const key = JSON.stringify(schema);
  if (!compiled.has(key)) compiled.set(key, ajv.compile(absolutize(schema)));
  return compiled.get(key);
};

// Checks every example of a parameter, header or media type against its schema.
function checkExamples(at, holder, { required, problem, status }) {
  const examples = Object.entries(holder.examples ?? {}).map(([name, ex]) => [name, deref(ex)?.value]);
  if ("example" in holder) examples.push(["example", holder.example]);
  if (required && !examples.length) fail(`${at}: no example`);
  if (!holder.schema) return fail(`${at}: no schema`);
  let validate;
  try {
    validate = validatorFor(holder.schema);
  } catch (error) {
    return fail(`${at}: schema does not compile: ${error.message}`);
  }
  for (const [name, value] of examples) {
    checks++;
    if (value === undefined) fail(`${at} example ${name}: no value`);
    else if (problem) {
      const entry = checkProblem(`${at} example ${name}`, value);
      if (entry && String(entry.status) !== status) fail(`${at} example ${name}: ${value.code} is not a ${status} code`);
    } else if (!validate(value)) fail(`${at} example ${name}: ${describe(validate.errors)}`);
  }
}

const operationIds = new Set();
const roles = ["anyone", "self", "viewer", "editor", "admin", "owner"];
/** The member roles from the least to the most access. */
const memberRoles = ["viewer", "editor", "admin", "owner"];
for (const [path, item] of Object.entries(api.paths ?? {})) {
  const pathParams = (item.parameters ?? []).map(deref);
  for (const method of ["get", "put", "post", "patch", "delete"]) {
    const op = item[method];
    if (!op) continue;
    checks++;
    const at = `${method.toUpperCase()} ${path}`;
    if (!op.operationId) fail(`${at}: no operationId`);
    else if (operationIds.has(op.operationId)) fail(`${at}: duplicate operationId ${op.operationId}`);
    operationIds.add(op.operationId);
    if (!op.summary) fail(`${at}: no summary`);
    if (!op.tags?.length) fail(`${at}: no tag`);
    for (const tag of op.tags ?? []) if (!api.tags?.some((t) => t.name === tag)) fail(`${at}: tag ${tag} is not declared`);

    // Authentication and authorization are documented on every operation.
    const security = op.security ?? api.security;
    if (!security?.length) fail(`${at}: no security requirement`);
    for (const requirement of security ?? []) {
      for (const scheme of Object.keys(requirement)) {
        if (!api.components?.securitySchemes?.[scheme]) fail(`${at}: unknown security scheme ${scheme}`);
      }
    }
    if (!roles.includes(op["x-required-role"])) fail(`${at}: x-required-role must be one of ${roles.join(", ")}`);
    // x-others-role: the role needed to act on what another member saved, when it is higher than x-required-role.
    const othersRole = op["x-others-role"];
    if (othersRole !== undefined && memberRoles.indexOf(othersRole) <= memberRoles.indexOf(op["x-required-role"])) {
      fail(`${at}: x-others-role must be a member role higher than x-required-role`);
    }
    // Public operations (the links of emails) need no sign-in: role anyone, an empty security requirement and a path
    // under /api/v1/public/ go together, so the backend can open exactly those paths.
    const isPublic = op["x-required-role"] === "anyone";
    const anonymous = security?.length === 1 && Object.keys(security[0]).length === 0;
    if (isPublic !== anonymous || isPublic !== path.startsWith("/api/v1/public/")) {
      fail(`${at}: role anyone, security [{}] and a path under /api/v1/public/ go together`);
    }
    // Secret API keys only read: the GETs of the Stats tag (stats:read) and of the Event schemas tag (schemas:read),
    // which refuse keys without the scope with 403 insufficient_scope.
    const acceptsApiKey = (security ?? []).some((requirement) => "apiKey" in requirement);
    const keyTags = ["Stats", "Event schemas"];
    if (acceptsApiKey !== (method === "get" && (op.tags ?? []).some((tag) => keyTags.includes(tag)))) {
      fail(`${at}: the apiKey scheme is for the GET operations of the Stats and Event schemas tags, and all of them`);
    }
    if (acceptsApiKey && !op.responses?.["403"]) fail(`${at}: accepts apiKey, so it documents 403 insufficient_scope`);

    const params = [...pathParams, ...(op.parameters ?? []).map(deref)];
    for (const name of path.match(/(?<=\{)[^}]+(?=\})/g) ?? []) {
      if (!params.some((p) => p.in === "path" && p.name === name)) fail(`${at}: path parameter ${name} is not defined`);
    }
    for (const param of params) {
      if (param.in === "path" && !path.includes(`{${param.name}}`)) fail(`${at}: path parameter ${param.name} is not in the path`);
      checkExamples(`${at} parameter ${param.name}`, param, {});
    }
    const isWrite = method !== "get";
    // A write whose response carries a secret opts out with x-idempotency: false, because a
    // replay would need the response, and with it the secret, stored. So do public writes, which have no caller to
    // store keys for and are idempotent by themselves.
    const acceptsKey = params.some((p) => p.in === "header" && p.name === "Idempotency-Key");
    if (op["x-idempotency"] === false) {
      if (!isWrite || acceptsKey) fail(`${at}: x-idempotency: false is for writes without Idempotency-Key`);
    } else if (isWrite && !acceptsKey) {
      fail(`${at}: writes must accept Idempotency-Key`);
    }

    const body = deref(op.requestBody);
    for (const [type, media] of Object.entries(body?.content ?? {})) {
      checkExamples(`${at} request ${type}`, media, { required: true });
    }

    // Every operation documents its success and error responses, with examples.
    const statuses = Object.keys(op.responses ?? {});
    if (!statuses.some((s) => s.startsWith("2"))) fail(`${at}: no 2xx response`);
    const expected = isPublic ? ["429", "500", "503"] : ["401", "429", "500", "503"];
    if (params.some((p) => p.in === "path")) expected.push("404");
    if (["editor", "admin", "owner"].includes(op["x-required-role"]) || othersRole || acceptsApiKey) expected.push("403");
    if (body || params.some((p) => p.in === "query")) expected.push("400", "422");
    if (isWrite) expected.push("422");
    for (const status of expected) if (!statuses.includes(status)) fail(`${at}: no ${status} response`);
    for (const [status, ref] of Object.entries(op.responses ?? {})) {
      const response = deref(ref);
      if (!response?.description) fail(`${at} ${status}: no description`);
      if (!response?.headers?.["X-Request-Id"]) fail(`${at} ${status}: no X-Request-Id header`);
      if (status === "429" && !response?.headers?.["Retry-After"]) fail(`${at} 429: no Retry-After header`);
      const isError = status >= "400";
      const content = Object.entries(response?.content ?? {});
      if (isError && !content.some(([type]) => type === "application/problem+json")) {
        fail(`${at} ${status}: errors must use application/problem+json`);
      }
      if (status !== "204" && !content.length) fail(`${at} ${status}: no content`);
      for (const [type, media] of content) {
        checkExamples(`${at} ${status} ${type}`, media, { required: true, problem: isError, status });
      }
      for (const [name, header] of Object.entries(response?.headers ?? {})) {
        checkExamples(`${at} ${status} header ${name}`, deref(header), {});
      }
    }
  }
}
// Metric names in the contract are the snake_case names of the glossary in docs/metrics.md,
// and the aggregate result has exactly one member per aggregate metric.
const glossary = readFileSync(join(root, "..", "docs", "metrics.md"), "utf8");
const glossaryMetrics = new Set(
  [...glossary.matchAll(/^\| \*\*([^*]+)\*\* \|/gm)].map((m) => m[1].toLowerCase().replaceAll(" ", "_")),
);
const apiSchemas = api.components?.schemas ?? {};
for (const [name, schema] of Object.entries(apiSchemas)) {
  if (!name.endsWith("Metric")) continue;
  for (const metric of schema.enum ?? []) {
    checks++;
    if (!glossaryMetrics.has(metric)) fail(`openapi.yaml ${name}: ${metric} is not a metric in docs/metrics.md`);
  }
}
for (const metric of Object.keys(apiSchemas.StatsRealtime?.properties ?? {}).filter((k) => k.startsWith("visitors"))) {
  checks++;
  if (!glossaryMetrics.has(metric)) fail(`openapi.yaml StatsRealtime: ${metric} is not a metric in docs/metrics.md`);
}
checks++;
const aggregateMembers = Object.keys(apiSchemas.AggregateResults?.properties ?? {}).sort();
if (JSON.stringify(aggregateMembers) !== JSON.stringify([...(apiSchemas.AggregateMetric?.enum ?? [])].sort())) {
  fail("openapi.yaml: AggregateResults must have one member per AggregateMetric");
}
checks++;
for (const [schema, member] of [["StatsAggregate", "results"], ["StatsAggregate", "comparison"]]) {
  const target = member === "results"
    ? apiSchemas[schema]?.properties?.[member]?.$ref
    : apiSchemas[schema]?.properties?.[member]?.properties?.results?.$ref;
  if (target !== "#/components/schemas/AggregateResults") {
    fail(`openapi.yaml: ${schema} ${member} must use AggregateResults`);
  }
}
checks++;
const pointMetrics = Object.keys(apiSchemas.TimeseriesPoint?.properties ?? {}).filter((k) => k !== "start").sort();
if (JSON.stringify(pointMetrics) !== JSON.stringify([...(apiSchemas.TimeseriesMetric?.enum ?? [])].sort())) {
  fail("openapi.yaml: TimeseriesPoint must have one member per TimeseriesMetric");
}

// Component examples that no operation uses are probably stale.
const used = JSON.stringify(api.paths);
for (const name of Object.keys(api.components?.examples ?? {})) {
  if (!used.includes(`"#/components/examples/${name}"`)) fail(`openapi.yaml: example ${name} is not used`);
}

// The problem details "type" of each code links to its section of docs-site/content/problems.md.
checks++;
let page = "";
try {
  page = readFileSync(PAGE, "utf8");
} catch {
  // reported below
}
if (page !== problemsPage(catalogue)) {
  fail("docs-site/content/problems.md is not up to date: run node scripts/problems-page.mjs");
}

// The API reference on the docs site lists the operations a secret API key can call.
checks++;
let reference = "";
try {
  reference = readFileSync(REFERENCE, "utf8");
} catch {
  // reported below
}
if (reference !== apiReference(api)) {
  fail("docs-site/content/developers/api-reference.md is not up to date: run node scripts/api-reference.mjs");
}

// --- Admin API -----------------------------------------------------------------------------
// admin-openapi.yaml: the staff-only Admin API (docs/ARCHITECTURE.md section 10.1). Its examples validate like those of
// openapi.yaml, under their own components; every operation is under /internal/admin/v1/, names a staff role and
// documents the errors every call can get (401, 403 for a missing second factor, 500).
const admin = parse(readFileSync(join(root, "admin-openapi.yaml"), "utf8"));
const adminComponentsId = `${schemaBase}admin-openapi-components.json`;
const adminAbsolutize = (node) => {
  if (Array.isArray(node)) return node.map(adminAbsolutize);
  if (!node || typeof node !== "object") return node;
  const out = {};
  for (const [key, value] of Object.entries(node)) {
    if (key === "$ref" && typeof value === "string") {
      out.$ref = value.startsWith("#/components/schemas/")
        ? `${adminComponentsId}#/$defs/${value.slice("#/components/schemas/".length)}`
        : new URL(value, schemaBase).href;
    } else out[key] = adminAbsolutize(value);
  }
  return out;
};
const adminDeref = (node) => (node?.$ref?.startsWith("#/") ? adminDeref(pointer(admin, node.$ref)) : node);
checks++;
if (!/^3\.1\./.test(admin.openapi)) fail(`admin-openapi.yaml: expected OpenAPI 3.1, found ${admin.openapi}`);
try {
  ajv.addSchema({ $id: adminComponentsId, $defs: adminAbsolutize(admin.components?.schemas ?? {}) });
} catch (error) {
  fail(`admin-openapi.yaml: component schemas do not compile: ${error.message}`);
}
function checkAdminExamples(at, holder, { required, problem, status }) {
  const examples = Object.entries(holder.examples ?? {}).map(([name, ex]) => [name, adminDeref(ex)?.value]);
  if ("example" in holder) examples.push(["example", holder.example]);
  if (required && !examples.length) fail(`${at}: no example`);
  if (!holder.schema) return fail(`${at}: no schema`);
  let validate;
  try {
    validate = ajv.compile(adminAbsolutize(holder.schema));
  } catch (error) {
    return fail(`${at}: schema does not compile: ${error.message}`);
  }
  for (const [name, value] of examples) {
    checks++;
    if (value === undefined) fail(`${at} example ${name}: no value`);
    else if (problem) {
      const entry = checkProblem(`${at} example ${name}`, value);
      if (entry && String(entry.status) !== status) fail(`${at} example ${name}: ${value.code} is not a ${status} code`);
    } else if (!validate(value)) fail(`${at} example ${name}: ${describe(validate.errors)}`);
  }
}
const adminOperationIds = new Set();
for (const [path, item] of Object.entries(admin.paths ?? {})) {
  const pathParams = (item.parameters ?? []).map(adminDeref);
  for (const method of ["get", "put", "post", "patch", "delete"]) {
    const op = item[method];
    if (!op) continue;
    checks++;
    const at = `admin ${method.toUpperCase()} ${path}`;
    if (!path.startsWith("/internal/admin/v1/")) fail(`${at}: Admin API paths start with /internal/admin/v1/`);
    if (!op.operationId) fail(`${at}: no operationId`);
    else if (adminOperationIds.has(op.operationId) || operationIds.has(op.operationId)) {
      fail(`${at}: duplicate operationId ${op.operationId}`);
    }
    adminOperationIds.add(op.operationId);
    if (!op.summary) fail(`${at}: no summary`);
    for (const tag of op.tags ?? []) if (!admin.tags?.some((t) => t.name === tag)) fail(`${at}: tag ${tag} is not declared`);
    if (!op.tags?.length) fail(`${at}: no tag`);
    if (!["support", "admin"].includes(op["x-staff-role"])) fail(`${at}: x-staff-role must be support or admin`);
    const security = op.security ?? admin.security;
    if (!security?.length || security.some((r) => !Object.keys(r).length)) fail(`${at}: every operation needs a token`);
    const params = [...pathParams, ...(op.parameters ?? []).map(adminDeref)];
    for (const name of path.match(/(?<=\{)[^}]+(?=\})/g) ?? []) {
      if (!params.some((p) => p.in === "path" && p.name === name)) fail(`${at}: path parameter ${name} is not defined`);
    }
    for (const param of params) checkAdminExamples(`${at} parameter ${param.name}`, param, {});
    const body = adminDeref(op.requestBody);
    for (const [type, media] of Object.entries(body?.content ?? {})) {
      checkAdminExamples(`${at} request ${type}`, media, { required: true });
    }
    // Writes record why: their body has a required reason (or a flag's note).
    if (method !== "get") {
      const schema = adminDeref(body?.content?.["application/json"]?.schema);
      if (!["reason", "note"].some((field) => schema?.required?.includes(field))) fail(`${at}: a write needs a reason`);
    }
    const statuses = Object.keys(op.responses ?? {});
    if (!statuses.some((s) => s.startsWith("2"))) fail(`${at}: no 2xx response`);
    const expected = ["401", "403", "500"];
    if (params.some((p) => p.in === "path")) expected.push("404");
    if (body || params.some((p) => p.in === "query")) expected.push("400", "422");
    for (const status of expected) if (!statuses.includes(status)) fail(`${at}: no ${status} response`);
    for (const [status, ref] of Object.entries(op.responses ?? {})) {
      const response = adminDeref(ref);
      if (!response?.description) fail(`${at} ${status}: no description`);
      if (!response?.headers?.["X-Request-Id"]) fail(`${at} ${status}: no X-Request-Id header`);
      const isError = status >= "400";
      const content = Object.entries(response?.content ?? {});
      if (isError && !content.some(([type]) => type === "application/problem+json")) {
        fail(`${at} ${status}: errors must use application/problem+json`);
      }
      if (status !== "204" && !content.length) fail(`${at} ${status}: no content`);
      for (const [type, media] of content) {
        checkAdminExamples(`${at} ${status} ${type}`, media, { required: true, problem: isError, status });
      }
    }
  }
}
const adminUsed = JSON.stringify(admin.paths);
for (const name of Object.keys(admin.components?.examples ?? {})) {
  if (!adminUsed.includes(`"#/components/examples/${name}"`)) fail(`admin-openapi.yaml: example ${name} is not used`);
}

// --- Result --------------------------------------------------------------------------------
if (problems.length) {
  console.error(`Contract validation failed (${problems.length} problem(s)):`);
  for (const p of problems) console.error(`  - ${p}`);
  process.exit(1);
}
console.log(`Contracts OK: ${checks} checks, ${codes.size} reason codes.`);
