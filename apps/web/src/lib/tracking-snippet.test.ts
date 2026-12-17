import { describe, expect, it } from "vitest";
import { productionKey, snippetConfig, trackingSnippets } from "@/lib/tracking-snippet";

const KEY = "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd";

describe("snippetConfig", () => {
  it("loads the script from this web app and sends to the local backend in development", () => {
    expect(snippetConfig({ NODE_ENV: "development" })).toEqual({
      scriptUrl: "http://localhost:3000/om.js",
      apiUrl: "http://localhost:8080",
    });
  });

  it("uses the web app's public URL, the backend URL in development and the explicit settings, without trailing slashes", () => {
    expect(snippetConfig({ AUTH_URL: "https://app.example.com/", BACKEND_URL: "http://127.0.0.1:9090" })).toEqual({
      scriptUrl: "https://app.example.com/om.js",
      apiUrl: "http://127.0.0.1:9090",
    });
    expect(
      snippetConfig({
        NODE_ENV: "production",
        AUTH_URL: "https://app.example.com",
        TRACKER_SCRIPT_URL: "https://cdn.example.com/om.js",
        TRACKING_API_URL: "https://api.example.com/",
      }),
    ).toEqual({ scriptUrl: "https://cdn.example.com/om.js", apiUrl: "https://api.example.com" });
  });

  it("leaves out the ingest URL in production without TRACKING_API_URL, because BACKEND_URL may be internal", () => {
    expect(snippetConfig({ NODE_ENV: "production", BACKEND_URL: "http://backend:8080" }).apiUrl).toBeUndefined();
  });
});

describe("productionKey", () => {
  it("picks the production environment's key", () => {
    const key = (environment: string, value: string) =>
      ({ environment, key: value, created_at: "2026-12-13T09:30:00Z", previous_key: null }) as const;
    expect(productionKey([key("staging", "om_pk_s"), key("production", KEY)])).toBe(KEY);
    expect(productionKey([key("staging", "om_pk_s")])).toBeUndefined();
  });
});

describe("trackingSnippets", () => {
  const config = { scriptUrl: "https://app.example.com/om.js", apiUrl: "https://api.example.com" };

  it("gives the plain HTML tag with the script, the key and the ingest URL", () => {
    expect(trackingSnippets(KEY, config)[0]).toEqual({
      id: "html",
      label: "HTML",
      code: `<script defer\n  src="https://app.example.com/om.js"\n  data-key="${KEY}"\n  data-api="https://api.example.com">\n</script>`,
    });
  });

  it("puts the key and the ingest URL in every framework's snippet, and no ingest URL when there is none", () => {
    const snippets = trackingSnippets(KEY, config);
    expect(snippets.map(({ label }) => label)).toEqual(["HTML", "React", "Next.js", "Vue", "WordPress"]);
    for (const { code } of snippets) {
      expect(code).toContain("https://app.example.com/om.js");
      expect(code).toContain(KEY);
      expect(code).toContain("https://api.example.com");
    }
    expect(snippets.find(({ id }) => id === "react")?.code).toContain(`    s.dataset.key = "${KEY}";\n    s.dataset.api = "https://api.example.com";`);
    expect(snippets.find(({ id }) => id === "wordpress")?.code).toContain(
      `echo '<script defer src="https://app.example.com/om.js" data-key="${KEY}" data-api="https://api.example.com"></script>';`,
    );

    for (const { code } of trackingSnippets(KEY, { scriptUrl: config.scriptUrl })) {
      expect(code).not.toMatch(/data-api|dataset\.api/);
    }
  });
});
