import { readFileSync } from "node:fs";
import { join } from "node:path";
import { Ajv2020 } from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import type { TrackedEvent } from "../src/index.js";

// The tracking protocol check of every body the SDK sends, with the same Ajv set-up as contracts/scripts/validate.mjs.

const validate = (() => {
  const path = join(import.meta.dirname, "../../../contracts/tracking-protocol.schema.json");
  const ajv = new Ajv2020({ allErrors: true, strict: true, strictRequired: false, allowUnionTypes: true });
  addFormats.default(ajv);
  for (const keyword of ["x-reason-code", "x-limits", "x-version"]) ajv.addKeyword(keyword);
  return ajv.compile(JSON.parse(readFileSync(path, "utf8")));
})();

/** Parses a request body and fails when it does not match the tracking protocol. */
export function parse(body: string): TrackedEvent[] {
  const json: unknown = JSON.parse(body);
  if (!validate(json)) throw new Error(`Body does not match the tracking protocol: ${JSON.stringify(validate.errors)}`);
  return (json as { events: TrackedEvent[] }).events;
}
