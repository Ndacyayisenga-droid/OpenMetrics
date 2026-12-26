// @vitest-environment node
import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

// Where a bundler does not take the package in (the Pages Router of Next.js renders it on the server with Node), Node
// loads dist/index.js itself, and its ESM resolver finds a deep import such as next/navigation only by its full file
// name, as the package has no exports map. tsc keeps the specifiers of the source, so each must resolve in Node.

const source = readFileSync(fileURLToPath(new URL("../src/index.tsx", import.meta.url)), "utf8");
const specifiers = [...source.matchAll(/^(?:import|export)\s[^;]*?from\s+"([^"]+)";/gms)].map((match) => match[1] ?? "");

/** Resolves each specifier as Node's ESM resolver does from this package, and says whether a file is there. */
function resolveInNode(names: string[]): Record<string, boolean> {
  const script = `
    import { existsSync } from "node:fs";
    import { fileURLToPath } from "node:url";
    const found = {};
    for (const name of ${JSON.stringify(names)}) {
      let url;
      try { url = import.meta.resolve(name); } catch { found[name] = false; continue; }
      found[name] = !url.startsWith("file:") || existsSync(fileURLToPath(url));
    }
    console.log(JSON.stringify(found));`;
  const cwd = fileURLToPath(new URL("..", import.meta.url));
  const result = spawnSync(process.execPath, ["--input-type=module", "-e", script], { cwd, encoding: "utf8" });
  expect(result.status, result.stderr).toBe(0);
  return JSON.parse(result.stdout) as Record<string, boolean>;
}

describe("the imports of the source", () => {
  it("are found", () => {
    expect(specifiers.length).toBeGreaterThan(2);
  });

  it("each resolve to a file in Node, without a bundler", () => {
    // GIVEN the specifiers of src/index.tsx, kept as they are in dist/index.js
    // WHEN Node's ESM resolver looks for each from this package
    const found = resolveInNode(specifiers);
    // THEN each names a file that exists
    expect(found).toEqual(Object.fromEntries(specifiers.map((name) => [name, true])));
  });
});
