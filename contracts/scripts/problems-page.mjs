// The documentation page of every reason code: docs-site/content/problems.md, served at
// https://docs.open-metrics.com/problems/, where the problem details "type" of each code
// (type_base + code) lands on the code's section (docs-site/Caddyfile redirects /problems/<code>).
//
//   node scripts/problems-page.mjs          writes the page
//   validate.mjs                            fails when the page is not what this generates
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "yaml";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
export const PAGE = join(root, "..", "docs-site", "content", "problems.md");

const GROUPS = [
  {
    scope: "api",
    heading: "API errors",
    intro:
      "Answers of the Management and Stats APIs (`/api/v1`) when a request is refused. The response is problem details with this `code`.",
  },
  {
    scope: "request",
    heading: "Tracking requests refused",
    intro:
      "Answers of the Tracking API (`/t/v1/events`) when the whole request is refused. Nothing was stored.",
  },
  {
    scope: "event",
    heading: "Events rejected or warned",
    intro:
      "One event of a tracking request: an entry of `rejected[]` (the event was not stored) or of `warnings[]` (the event was stored). The Event Explorer and the tracker's debug build show the same codes.",
  },
  {
    scope: "field",
    heading: "Field errors",
    intro:
      "Entries of the `errors[]` array of a `validation_failed` answer. Each has the `pointer` of the field, such as `/name` or `#/query/range`, and one of these codes.",
  },
];

/** One line of facts about a code: its status, outcome and whether sending it again can help. */
function facts(code) {
  const outcome = {
    reject_request: "Request refused",
    reject_event: "Event rejected",
    warn: "Event stored with a warning",
  }[code.outcome];
  return [
    `\`${code.code}\``,
    `HTTP ${code.status}`,
    outcome,
    code.retry ? "Retry can help" : "Do not retry unchanged",
  ].join(" · ");
}

/** The page's Markdown, generated from reason-codes.yaml. */
export function problemsPage(catalogue) {
  const lines = [
    "<!-- Generated from contracts/reason-codes.yaml by contracts/scripts/problems-page.mjs: do not edit. -->",
    "",
    "# Error codes",
    "",
    "Every Open Metrics API reports a problem the same way: a JSON body of the type `application/problem+json`",
    "([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457)) with a machine-readable `code`. Programs should switch on",
    "`code`; `title` is the same for every occurrence of a code, and `detail` explains this one.",
    "",
    "```json",
    "{",
    '  "type": "https://docs.open-metrics.com/problems/validation_failed",',
    '  "title": "Request has invalid fields",',
    '  "status": 422,',
    '  "code": "validation_failed",',
    '  "detail": "1 field is invalid.",',
    '  "request_id": "01JF3Q8Z5K2M7N9P4R6T8V0X30",',
    '  "errors": [{ "pointer": "/shared", "code": "unknown_member", "detail": "Is not a member of this request body." }]',
    "}",
    "```",
    "",
    "The `type` link of each answer opens its code on this page. Quote the `request_id` when you ask for help.",
    "Codes are never renamed; new ones can be added, so handle a code you do not know like any other with the",
    "same HTTP status.",
  ];
  for (const group of GROUPS) {
    const codes = catalogue.codes.filter(
      (code) => code.scopes[0] === group.scope,
    );
    lines.push("", `## ${group.heading}`, "", group.intro);
    for (const code of codes) {
      // References to the architecture document ("section 10.2") and to reason-codes.md mean nothing to readers.
      const meaning = String(code.meaning)
        .trim()
        .replace(/\s+/g, " ")
        .replace(/ \((?:see [^)]*\.md|section [\d.]+)\)/g, "");
      lines.push(
        "",
        `### ${code.title} {#${code.code}}`,
        "",
        facts(code),
        "",
        meaning,
      );
    }
  }
  return lines.join("\n") + "\n";
}

export function catalogue() {
  return parse(readFileSync(join(root, "reason-codes.yaml"), "utf8"));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  writeFileSync(PAGE, problemsPage(catalogue()));
  console.log(`Wrote ${PAGE}`);
}
