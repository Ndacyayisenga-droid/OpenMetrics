// The reference of the operations a secret API key can call: docs-site/content/developers/api-reference.md,
// generated from openapi.yaml (every parameter, the response's fields, an example and the errors).
//
//   node scripts/api-reference.mjs          writes the page
//   validate.mjs                            fails when the page is not what this generates
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "yaml";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
export const REFERENCE = join(
  root,
  "..",
  "docs-site",
  "content",
  "developers",
  "api-reference.md",
);

/** The scope a key needs, by the operation's tag (the apiKey security scheme's description). */
const SCOPES = { Stats: "stats:read", "Event schemas": "schemas:read" };
const MAX_DEPTH = 4;
const MAX_EXAMPLE_ITEMS = 3;

/** Text from the contract for readers: links instead of references to the repository's documents and tags. */
const forReaders = (text) =>
  String(text ?? "")
    .replace(/\s\((?:ARCHITECTURE\.md\s+)?section\s+[\d.]+\)/g, "")
    .replace(/docs\/metrics\.md/g, "[Metrics](../use/metrics.md)")
    .replace(/the\s+Stats\s+tag/gi, "[Stats](#stats)");
const oneLine = (text) => forReaders(text).trim().replace(/\s+/g, " ");
/** Text for a table cell: backslashes and pipes escaped, so that neither ends the cell nor escapes what follows. */
const cell = (text) => oneLine(text).replace(/\\/g, "\\\\").replace(/\|/g, "\\|");

/** Resolves a local `$ref` (`#/components/...`); references to other files are left as they are. */
function resolver(api) {
  return function resolve(node) {
    let current = node;
    while (
      current &&
      typeof current.$ref === "string" &&
      current.$ref.startsWith("#/")
    ) {
      current = current.$ref
        .slice(2)
        .split("/")
        .reduce(
          (value, key) => value?.[key.replace(/~1/g, "/").replace(/~0/g, "~")],
          api,
        );
    }
    return current;
  };
}

export function apiReference(api) {
  const resolve = resolver(api);

  /** The schema with `allOf` merged into one object. */
  function flat(node) {
    const schema = resolve(node) ?? {};
    if (!schema.allOf) return schema;
    const parts = schema.allOf.map(flat);
    return {
      ...schema,
      type: "object",
      properties: Object.assign(
        {},
        ...parts.map((part) => part.properties ?? {}),
        schema.properties ?? {},
      ),
      required: [
        ...parts.flatMap((part) => part.required ?? []),
        ...(schema.required ?? []),
      ],
    };
  }

  /** A short description of a schema's type, such as `string (date)`, `integer or null` or one of its values. */
  function typeOf(node) {
    const schema = flat(node);
    if (schema.enum)
      return `one of ${schema.enum.map((value) => `\`${value}\``).join(", ")}`;
    if (schema.const !== undefined) return `\`${schema.const}\``;
    if (schema.oneOf || schema.anyOf)
      return (schema.oneOf ?? schema.anyOf).map(typeOf).join(" or ");
    const types = [
      schema.type ?? (schema.properties ? "object" : "any"),
    ].flat();
    return types
      .map((type) => {
        if (type === "array")
          return `array of ${schema.items ? typeOf(schema.items) : "any"}`;
        if (type === "null") return "null";
        return schema.format ? `${type} (${schema.format})` : type;
      })
      .join(" or ");
  }

  /** The object schema inside a schema, an array's items or one branch of a nullable type, if there is one. */
  function objectIn(node) {
    const schema = flat(node);
    if (schema.properties) return schema;
    if (schema.items) return objectIn(schema.items);
    const branches = (schema.oneOf ?? schema.anyOf ?? [])
      .map(flat)
      .filter((branch) => branch.properties);
    return branches.length === 1 ? branches[0] : null;
  }

  /** One row per field, nested fields as `parent.child` and array elements as `list[].child`. */
  function fields(node, prefix = "", depth = 0, seen = new Set()) {
    const schema = objectIn(node);
    if (!schema || depth >= MAX_DEPTH || seen.has(schema)) return [];
    const rows = [];
    for (const [name, property] of Object.entries(schema.properties)) {
      const resolved = flat(property);
      const path = prefix + name;
      const required = (schema.required ?? []).includes(name) ? "yes" : "no";
      rows.push(
        `| \`${path}\` | ${cell(typeOf(property))} | ${required} | ${cell(property.description ?? resolved.description)} |`,
      );
      const isArray = [resolved.type].flat().includes("array");
      rows.push(
        ...fields(
          property,
          `${path}${isArray ? "[]" : ""}.`,
          depth + 1,
          new Set([...seen, schema]),
        ),
      );
    }
    return rows;
  }

  /** The example value with long arrays cut to a few elements. */
  function shorten(value) {
    if (Array.isArray(value))
      return value.slice(0, MAX_EXAMPLE_ITEMS).map(shorten);
    if (value && typeof value === "object") {
      return Object.fromEntries(
        Object.entries(value).map(([key, inner]) => [key, shorten(inner)]),
      );
    }
    return value;
  }

  const operations = [];
  for (const [path, item] of Object.entries(api.paths)) {
    for (const method of ["get", "post", "put", "patch", "delete"]) {
      const operation = item[method];
      if (
        !operation ||
        !JSON.stringify(operation.security ?? api.security).includes('"apiKey"')
      )
        continue;
      const tag = operation.tags?.[0];
      if (!SCOPES[tag])
        throw new Error(
          `${operation.operationId} accepts API keys but its tag ${tag} has no scope here`,
        );
      operations.push({
        path,
        method,
        operation,
        parameters: [
          ...(item.parameters ?? []),
          ...(operation.parameters ?? []),
        ],
      });
    }
  }

  const lines = [
    "<!-- Generated from contracts/openapi.yaml by contracts/scripts/api-reference.mjs: do not edit. -->",
    "",
    "# API reference",
    "",
    "Every request a secret [API key](api-keys.md) can make, with each parameter, the fields of the answer, an",
    "example and the errors. For a first request, limits and tips, start with the [Stats API](stats-api.md) page.",
    "",
    "Send the key in the `Authorization` header to `https://api.staging.open-metrics.com`:",
    "",
    "```sh",
    'curl "https://api.staging.open-metrics.com/api/v1/sites/SITE_ID/stats/aggregate?range=30d" \\',
    '  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"',
    "```",
    "",
    "Errors are problem details with a `code`; each is explained under [Error codes](../problems.md).",
  ];

  for (const tag of Object.keys(SCOPES)) {
    const group = operations.filter(
      ({ operation }) => operation.tags[0] === tag,
    );
    if (!group.length) continue;
    const description = api.tags?.find(
      (entry) => entry.name === tag,
    )?.description;
    lines.push(
      "",
      `## ${tag}`,
      "",
      `These need a key with the \`${SCOPES[tag]}\` scope.`,
    );
    if (description) lines.push("", forReaders(description).trim());
    for (const { path, method, operation, parameters } of group) {
      lines.push(
        "",
        `### ${oneLine(operation.summary)} {#${operation.operationId}}`,
        "",
        `\`${method.toUpperCase()} ${path}\``,
      );
      if (operation.description)
        lines.push("", forReaders(operation.description).trim());

      const resolvedParameters = parameters
        .map(resolve)
        .filter((parameter) => parameter.in !== "header");
      if (resolvedParameters.length) {
        lines.push(
          "",
          "| Parameter | In | Type | Required | Description |",
          "| --- | --- | --- | --- | --- |",
        );
        for (const parameter of resolvedParameters) {
          const schema = flat(parameter.schema);
          const defaultValue =
            schema.default !== undefined
              ? ` Default: \`${schema.default}\`.`
              : "";
          lines.push(
            `| \`${parameter.name}\` | ${parameter.in} | ${cell(typeOf(parameter.schema))} | ${parameter.required ? "yes" : "no"} | ${cell(
              (parameter.description ?? schema.description ?? "") +
                defaultValue,
            )} |`,
          );
        }
      }

      const success = Object.entries(operation.responses).find(([status]) =>
        status.startsWith("2"),
      );
      if (success) {
        const [status, response] = [success[0], resolve(success[1])];
        const content = response.content?.["application/json"];
        lines.push("", `**${status}**: ${oneLine(response.description)}`);
        const rows = content ? fields(content.schema) : [];
        if (rows.length)
          lines.push(
            "",
            "| Field | Type | Always | Description |",
            "| --- | --- | --- | --- |",
            ...rows,
          );
        const example = content && Object.values(content.examples ?? {})[0];
        const value = example ? resolve(example).value : content?.example;
        if (value !== undefined) {
          lines.push(
            "",
            "Example (long lists shortened):",
            "",
            "```json",
            JSON.stringify(shorten(value), null, 2),
            "```",
          );
        }
      }

      const errors = Object.entries(operation.responses).filter(
        ([status]) => !status.startsWith("2"),
      );
      if (errors.length) {
        lines.push("", "Errors:", "");
        for (const [status, response] of errors)
          lines.push(
            `- **${status}**: ${oneLine(resolve(response).description)}`,
          );
      }
    }
  }
  return lines.join("\n") + "\n";
}

export function api() {
  return parse(readFileSync(join(root, "openapi.yaml"), "utf8"));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  writeFileSync(REFERENCE, apiReference(api()));
  console.log(`Wrote ${REFERENCE}`);
}
