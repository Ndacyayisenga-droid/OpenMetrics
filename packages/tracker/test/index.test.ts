import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { parse } from "./helpers";

// The script entry reads its configuration from its own script tag (document.currentScript).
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
afterEach(() => vi.unstubAllGlobals());

describe("script tag", () => {
  it("sends to the script's origin with the key from data-key", async () => {
    scriptTag({ src: "https://cdn.example.net/v1/om.js", "data-key": "om_pk_abc" });
    await import("../src/index");

    expect(fetch).toHaveBeenCalledTimes(1);
    const [url, init] = fetch.mock.calls[0]!;
    expect(url).toBe("https://cdn.example.net/t/v1/events?key=om_pk_abc");
    expect(parse(init.body as string)).toEqual([
      expect.objectContaining({ name: "pageview", url: window.location.href }),
    ]);
  });

  it("sends to data-api when it is set", async () => {
    scriptTag({
      src: "https://cdn.example.net/om.js",
      "data-key": "om_pk_abc",
      "data-api": "https://stats.shop.example.com/om",
    });
    await import("../src/index");
    expect(fetch.mock.calls[0]![0]).toBe("https://stats.shop.example.com/om/t/v1/events?key=om_pk_abc");
  });

  it("sends nothing and warns without data-key", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    scriptTag({ src: "https://cdn.example.net/om.js" });
    await import("../src/index");
    expect(fetch).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledWith(expect.stringContaining("data-key"));
  });
});
