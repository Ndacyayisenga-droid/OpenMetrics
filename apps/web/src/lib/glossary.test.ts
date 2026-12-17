import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { GLOSSARY_IDS, GROUND_RULES, LIMITATIONS, glossaryDefinition, glossaryShownOn, glossaryTerm } from "@/lib/glossary";
import { t } from "@/lib/messages";

// docs/metrics.md is the glossary's source; the product shows it from the message catalogue. These tests keep the two
// saying the same, so a changed definition fails here until both are changed.

const docs = readFileSync(join(import.meta.dirname, "..", "..", "..", "..", "docs", "metrics.md"), "utf8");

/** Text without Markdown emphasis and code marks, with straight quotes. */
const plain = (text: string) =>
  text.replace(/\*\*|`/g, "").replace(/[“”]/g, '"').replace(/’/g, "'").replace(/\s+/g, " ").trim();

/** The lines of a `## heading` section. */
function section(heading: string): string[] {
  const start = docs.indexOf(`\n## ${heading}\n`);
  expect(start, `docs/metrics.md has a "${heading}" section`).toBeGreaterThan(-1);
  const end = docs.indexOf("\n## ", start + 1);
  return docs.slice(start, end === -1 ? undefined : end).split("\n");
}

/** The body rows of the first table in a section, as plain cells. */
function tableRows(heading: string): string[][] {
  return section(heading)
    .filter((line) => line.startsWith("|"))
    .slice(2)
    .map((line) => line.slice(1, -1).split(" | ").map(plain));
}

describe("the metric glossary", () => {
  it("defines the metrics of docs/metrics.md, in its order and words", () => {
    const product = GLOSSARY_IDS.map((id) => [glossaryTerm(id), glossaryDefinition(id), glossaryShownOn(id)].map((key) => plain(t(key))));

    expect(product).toEqual(tableRows("Definitions"));
  });

  it("states the ground rules of docs/metrics.md", () => {
    const rules = section("Ground rules").filter((line) => line.startsWith("- ")).map((line) => plain(line.slice(2)));

    expect(GROUND_RULES.map((rule) => plain(`${t(`glossary.rule.${rule}.title`)} ${t(`glossary.rule.${rule}.text`)}`))).toEqual(rules);
  });

  it("lists the known limitations of docs/metrics.md", () => {
    const product = LIMITATIONS.map((row) =>
      (["effect", "direction", "cause"] as const).map((column) => plain(t(`glossary.limitation.${row}.${column}`))),
    );

    expect(product).toEqual(tableRows("Known limitations"));
  });
});
