import { readFileSync } from "node:fs";
import { join } from "node:path";
import { Ajv2020 } from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { JSDOM } from "jsdom";
import { vi } from "vitest";

// Shared by the SDK tests (@openmetrics/react, @openmetrics/next): a fresh browser window per test, made the global
// window, so trackers of earlier tests never see its navigation; and the tracking protocol check of every body sent.

interface SentEvent {
  event_id: string;
  name: string;
  url: string;
  referrer?: string;
  properties?: Record<string, unknown>;
  revenue?: { amount: string | number; currency: string };
}

const validate = (() => {
  const path = join(import.meta.dirname, "../../../contracts/tracking-protocol.schema.json");
  // The same Ajv set-up as contracts/scripts/validate.mjs.
  const ajv = new Ajv2020({ allErrors: true, strict: true, strictRequired: false, allowUnionTypes: true });
  addFormats.default(ajv);
  for (const keyword of ["x-reason-code", "x-limits", "x-version"]) ajv.addKeyword(keyword);
  return ajv.compile(JSON.parse(readFileSync(path, "utf8")));
})();

/** Parses a request body and fails when it does not match the tracking protocol. */
export function parse(body: string): SentEvent[] {
  const json: unknown = JSON.parse(body);
  if (!validate(json)) throw new Error(`Body does not match the tracking protocol: ${JSON.stringify(validate.errors)}`);
  return (json as { events: SentEvent[] }).events;
}

/**
 * Makes a fresh window the global one and resets the module registry, so the next dynamic imports (React, the SDK and
 * the tracker's single instance) start over in it. Undo with vi.unstubAllGlobals().
 */
export function freshPage(url = "https://shop.example.com/") {
  vi.resetModules();
  const dom = new JSDOM("<!doctype html><html><body></body></html>", { url, pretendToBeVisual: true });
  const win = dom.window as unknown as Window & typeof globalThis;
  const fetch = vi.fn<(url: string, init: RequestInit) => Promise<Response>>();
  fetch.mockResolvedValue(new Response(null, { status: 202 }));
  Object.assign(win, { fetch });
  for (const name of ["window", "document", "navigator", "history", "location", "HTMLElement", "Node", "Event", "MouseEvent"] as const) {
    vi.stubGlobal(name, name == "window" ? win : win[name]);
  }
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  /** The events of every fetch, in order. */
  const fetched = () => fetch.mock.calls.flatMap(([, init]) => parse(init.body as string));
  return { win, fetch, fetched };
}
