import { describe, expect, it } from "vitest";
import { DOCS, DOCS_REDIRECTS, DOCS_URL, docsUrl } from "@/lib/docs";

describe("docsUrl", () => {
  it("links to the documentation site", () => {
    expect(DOCS_URL).toBe("https://docs.open-metrics.com");
    expect(docsUrl()).toBe("https://docs.open-metrics.com/");
  });

  it("adds the page and its section", () => {
    expect(docsUrl("/integrate/proxy/#check")).toBe("https://docs.open-metrics.com/integrate/proxy/#check");
    expect(docsUrl("support/")).toBe("https://docs.open-metrics.com/support/");
  });
});

describe("DOCS_REDIRECTS", () => {
  it("sends every former documentation page of the app to the documentation site", () => {
    const to = (source: string) => DOCS_REDIRECTS.find((redirect) => redirect.source === source)?.destination;
    expect(to("/docs")).toBe("https://docs.open-metrics.com/");
    expect(to("/docs/installation")).toBe("https://docs.open-metrics.com/integrate/website/");
    expect(to("/docs/stats-api")).toBe("https://docs.open-metrics.com/developers/stats-api/");
    expect(to("/docs/glossary")).toBe("/glossary");
    expect(DOCS_REDIRECTS.at(-1)).toEqual({ source: "/docs/:path*", destination: "https://docs.open-metrics.com/" });
  });

  it("links only to pages of the documentation site", () => {
    for (const path of Object.values(DOCS)) expect(path).toMatch(/^\/([a-z-]+\/)*(#[a-z-]+)?$/);
  });
});
