import { readFileSync } from "node:fs";
import { join } from "node:path";
import { Ajv2020 } from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { JSDOM } from "jsdom";
import { vi } from "vitest";

/** A fresh browser window per test, so the tracker's history wrappers never stack. */
export function browser(url = "https://shop.example.com/", referrer = "") {
  const dom = new JSDOM("<!doctype html><html><body></body></html>", { url, ...(referrer && { referrer }) });
  const win = dom.window as unknown as Window & typeof globalThis;
  let visibility: DocumentVisibilityState = "visible";
  Object.defineProperty(win.document, "visibilityState", { get: () => visibility });
  const fetch = vi.fn<(url: string, init: RequestInit) => Promise<Response>>();
  fetch.mockResolvedValue(new Response(null, { status: 202 }));
  const sendBeacon = vi.fn<(url: string, data: string) => boolean>(() => true);
  Object.assign(win, { fetch });
  Object.defineProperty(win.navigator, "sendBeacon", { value: sendBeacon });

  /** The events of every fetch, in order. */
  const fetched = () => fetch.mock.calls.flatMap(([, init]) => parse(init.body as string));
  /** The events of every beacon, in order. */
  const beaconed = () => sendBeacon.mock.calls.flatMap(([, data]) => parse(data));
  const hide = (event: "pagehide" | "visibilitychange") => {
    visibility = "hidden";
    if (event == "pagehide") win.dispatchEvent(new win.Event("pagehide"));
    else win.document.dispatchEvent(new win.Event("visibilitychange"));
  };
  return { win, fetch, sendBeacon, fetched, beaconed, hide };
}

export interface SentEvent {
  event_id: string;
  name: string;
  url: string;
  referrer?: string;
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
  if (!validate(json)) {
    throw new Error(`Body does not match the tracking protocol: ${JSON.stringify(validate.errors)}`);
  }
  return (json as { events: SentEvent[] }).events;
}
