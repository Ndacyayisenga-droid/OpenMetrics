import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { parse } from "./helpers";

// The script entry reads its configuration from its own script tag (document.currentScript). A file of its own:
// the click listeners of a tracker started in another test would stay on the shared document.
function scriptTag(attributes: Record<string, string>) {
  const script = document.createElement("script");
  for (const [name, value] of Object.entries(attributes)) script.setAttribute(name, value);
  Object.defineProperty(document, "currentScript", { value: script, configurable: true });
}

const fetch = vi.fn<(url: string, init: RequestInit) => Promise<Response>>();

beforeEach(() => {
  vi.resetModules();
  fetch.mockReset().mockResolvedValue(new Response(null, { status: 202 }));
  vi.stubGlobal("fetch", fetch);
});
afterEach(() => {
  vi.unstubAllGlobals();
  delete window.openmetrics;
});

describe("script tag with data-downloads", () => {
  it("tracks the default extensions for data-downloads without a value, and leaves the other opt-ins off", async () => {
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc", "data-downloads": "" });
    await import("../src/index");
    for (const href of ["https://github.com/example", window.location.origin + "/manual.pdf"]) {
      const a = document.createElement("a");
      a.href = href;
      a.addEventListener("click", (e) => e.preventDefault());
      document.body.append(a);
      a.click();
    }

    const names = fetch.mock.calls.flatMap(([, init]) => parse(init.body as string)).map((e) => e.name);
    expect(names).toEqual(["pageview", "file_download"]);
  });
});
