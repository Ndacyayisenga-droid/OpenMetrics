import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { debugSnippet, packageApiUrl, packageSnippets, productionKey, proxySetup, publicApiUrl, serverSnippet, snippetConfig, trackingSnippets } from "@/lib/tracking-snippet";

const KEY = "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd";
const releases = join(__dirname, "..", "..", "..", "..", "packages", "tracker", "releases");

const RELEASE = { file: "om.0123456789abcdef.js", integrity: "sha384-abc" };

describe("snippetConfig", () => {
  it("loads the latest release from this web app and sends to the local backend in development", () => {
    expect(snippetConfig({ NODE_ENV: "development" }, RELEASE)).toEqual({
      scriptUrl: "http://localhost:3000/s/om.0123456789abcdef.js",
      integrity: "sha384-abc",
      apiUrl: "http://localhost:8080",
    });
  });

  it("uses the web app's public URL, the backend URL in development and the explicit settings, without trailing slashes", () => {
    expect(snippetConfig({ AUTH_URL: "https://app.example.com/", BACKEND_URL: "http://127.0.0.1:9090" }, RELEASE)).toMatchObject({
      scriptUrl: "https://app.example.com/s/om.0123456789abcdef.js",
      apiUrl: "http://127.0.0.1:9090",
    });
    expect(
      snippetConfig(
        {
          NODE_ENV: "production",
          AUTH_URL: "https://app.example.com",
          TRACKER_CDN_URL: "https://cdn.example.com/",
          TRACKING_API_URL: "https://api.example.com/",
        },
        RELEASE,
      ),
    ).toMatchObject({ scriptUrl: "https://cdn.example.com/s/om.0123456789abcdef.js", apiUrl: "https://api.example.com" });
  });

  it("leaves out the ingest URL in production without TRACKING_API_URL, because BACKEND_URL may be internal", () => {
    expect(snippetConfig({ NODE_ENV: "production", BACKEND_URL: "http://backend:8080" }).apiUrl).toBeUndefined();
  });

  it("sends to the web app's origin in production when the script comes from a CDN, which does not route ingest", () => {
    const env = { NODE_ENV: "production", AUTH_URL: "https://app.example.com", TRACKER_CDN_URL: "https://cdn.example.com" };
    expect(snippetConfig(env, RELEASE).apiUrl).toBe("https://app.example.com");
  });

  it("uses the release named in packages/tracker/releases/latest.json, which is served at /s/", () => {
    const latest = JSON.parse(readFileSync(join(releases, "latest.json"), "utf8"));
    const code = readFileSync(join(releases, latest.file));

    expect(snippetConfig({ NODE_ENV: "development" })).toMatchObject({
      scriptUrl: `http://localhost:3000/s/${latest.file}`,
      integrity: `sha384-${createHash("sha384").update(code).digest("base64")}`,
    });
  });
});

describe("publicApiUrl", () => {
  it("names the backend's own origin when it has one, without trailing slashes", () => {
    expect(publicApiUrl({ NODE_ENV: "production", AUTH_URL: "https://app.example.com", TRACKING_API_URL: "https://api.example.com/" })).toBe(
      "https://api.example.com",
    );
  });

  it("names the web app's origin in production, never the internal BACKEND_URL", () => {
    expect(publicApiUrl({ NODE_ENV: "production", AUTH_URL: "https://app.example.com/", BACKEND_URL: "http://backend:8080" })).toBe(
      "https://app.example.com",
    );
  });

  it("names the local backend in development", () => {
    expect(publicApiUrl({ NODE_ENV: "development" })).toBe("http://localhost:8080");
    expect(publicApiUrl({ BACKEND_URL: "http://127.0.0.1:9090/" })).toBe("http://127.0.0.1:9090");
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
  const config = { scriptUrl: "https://app.example.com/om.js", integrity: "sha384-abc", apiUrl: "https://api.example.com" };

  it("gives the plain HTML tag with the script, the key and the ingest URL", () => {
    expect(trackingSnippets(KEY, config)[0]).toEqual({
      id: "html",
      label: "HTML",
      code: `<script defer\n  src="https://app.example.com/om.js"\n  integrity="sha384-abc"\n  crossorigin="anonymous"\n  data-key="${KEY}"\n  data-api="https://api.example.com">\n</script>`,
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
    expect(snippets.find(({ id }) => id === "react")?.code).toContain(
      `    s.integrity = "sha384-abc";\n    s.crossOrigin = "anonymous";\n    s.dataset.key = "${KEY}";\n    s.dataset.api = "https://api.example.com";`,
    );
    expect(snippets.find(({ id }) => id === "next")?.code).toContain(`  integrity="sha384-abc"\n  crossOrigin="anonymous"\n`);
    expect(snippets.find(({ id }) => id === "wordpress")?.code).toContain(
      `echo '<script defer src="https://app.example.com/om.js" integrity="sha384-abc" crossorigin="anonymous" data-key="${KEY}" data-api="https://api.example.com"></script>';`,
    );

    for (const { code } of trackingSnippets(KEY, { scriptUrl: config.scriptUrl })) {
      expect(code).not.toMatch(/data-api|dataset\.api|integrity|crossorigin/i);
    }
  });

  it("adds data-dnt to every snippet of a site that honours Do-Not-Track, and only then", () => {
    const snippets = trackingSnippets(KEY, config, { dnt: true });
    expect(snippets[0]!.code).toContain(`  data-api="https://api.example.com"\n  data-dnt="">\n</script>`);
    expect(snippets.find(({ id }) => id === "react")?.code).toContain(`    s.dataset.dnt = "";\n    document.head.appendChild(s);`);
    for (const { code } of snippets) expect(code).toMatch(/data-dnt|dataset\.dnt/);
    for (const { code } of [...trackingSnippets(KEY, config), ...trackingSnippets(KEY, config, { dnt: false })]) {
      expect(code).not.toMatch(/dnt/);
    }
  });
});

describe("debugSnippet", () => {
  it("is the HTML snippet with the debug build of the latest release", () => {
    // GIVEN
    const release = { ...RELEASE, debug: { file: "om.debug.fedcba9876543210.js", integrity: "sha384-debug" } };

    // WHEN
    const code = debugSnippet(KEY, { AUTH_URL: "https://app.example.com", NODE_ENV: "production", TRACKING_API_URL: "https://ingest.example.com" }, release);

    // THEN
    expect(code).toBe(
      [
        "<script defer",
        '  src="https://app.example.com/s/om.debug.fedcba9876543210.js"',
        '  integrity="sha384-debug"',
        '  crossorigin="anonymous"',
        `  data-key="${KEY}"`,
        '  data-api="https://ingest.example.com">',
        "</script>",
      ].join("\n"),
    );
  });

  it("names a debug build that is released, with its integrity hash", () => {
    const latest = JSON.parse(readFileSync(join(releases, "latest.json"), "utf8"));
    const file = readFileSync(join(releases, latest.debug.file));
    expect(latest.debug.file).toMatch(/^om\.debug\.[0-9a-f]{16}\.js$/);
    expect(`sha384-${createHash("sha384").update(file).digest("base64")}`).toBe(latest.debug.integrity);
    expect(debugSnippet(KEY, { NODE_ENV: "development" })).toContain(`/s/${latest.debug.file}"`);
  });
});

describe("proxySetup", () => {
  it("forwards to the script's origin and ingest's, and loads the script through the website's own /m", () => {
    // WHEN
    const setup = proxySetup(KEY, { AUTH_URL: "https://app.example.com/", NODE_ENV: "production", TRACKING_API_URL: "https://ingest.example.com/" }, RELEASE);

    // THEN
    expect(setup.scriptOrigin).toBe("https://app.example.com");
    expect(setup.ingestOrigin).toBe("https://ingest.example.com");
    expect(setup.snippet).toBe(
      [
        "<script defer",
        '  src="/m/s/om.0123456789abcdef.js"',
        '  integrity="sha384-abc"',
        '  crossorigin="anonymous"',
        `  data-key="${KEY}"`,
        '  data-api="/m">',
        "</script>",
      ].join("\n"),
    );
  });

  it("forwards events to the script's origin when the snippet sends them there", () => {
    expect(proxySetup(KEY, { AUTH_URL: "https://app.example.com", NODE_ENV: "production" }, RELEASE)).toMatchObject({
      scriptOrigin: "https://app.example.com",
      ingestOrigin: "https://app.example.com",
    });
  });

  it("forwards the script to the CDN and events to the web app, which routes them to ingest", () => {
    const env = { NODE_ENV: "production", AUTH_URL: "https://app.example.com", TRACKER_CDN_URL: "https://cdn.example.com" };
    expect(proxySetup(KEY, env, RELEASE)).toMatchObject({ scriptOrigin: "https://cdn.example.com", ingestOrigin: "https://app.example.com" });
  });
});

describe("packageApiUrl", () => {
  it("is the snippet's data-api, or the script's origin when the snippet sends there", () => {
    expect(packageApiUrl({ NODE_ENV: "production", AUTH_URL: "https://app.example.com", TRACKING_API_URL: "https://ingest.example.com/" }, RELEASE)).toBe(
      "https://ingest.example.com",
    );
    expect(packageApiUrl({ NODE_ENV: "production", AUTH_URL: "https://app.example.com/" }, RELEASE)).toBe("https://app.example.com");
    expect(packageApiUrl({ NODE_ENV: "development" }, RELEASE)).toBe("http://localhost:8080");
  });
});

describe("packageSnippets", () => {
  it("installs each package with the key and the api", () => {
    // WHEN
    const snippets = packageSnippets(KEY, "https://ingest.example.com");

    // THEN
    expect(snippets.map((snippet) => snippet.label)).toEqual(["Next.js", "React", "Vue", "JavaScript"]);
    expect(snippets[0]!.code).toContain("npm install @openmetrics/next");
    expect(snippets[0]!.code).toContain(`<OpenMetrics trackingKey="${KEY}" api="https://ingest.example.com" />`);
    expect(snippets[1]!.code).toContain(`<OpenMetricsProvider trackingKey="${KEY}" api="https://ingest.example.com">`);
    expect(snippets[2]!.code).toContain("npm install @openmetrics/vue");
    expect(snippets[2]!.code).toContain(`.use(OpenMetrics, { trackingKey: "${KEY}", api: "https://ingest.example.com" })`);
    expect(snippets[3]!.code).toContain(`init({ key: "${KEY}", api: "https://ingest.example.com" });`);
  });
});

describe("serverSnippet", () => {
  it("creates the Node.js client with the secret key from the environment, the tracking key and the api", () => {
    // WHEN
    const code = serverSnippet(KEY, "https://ingest.example.com");

    // THEN
    expect(code).toContain("npm install @openmetrics/node");
    expect(code).toContain("apiKey: process.env.OPENMETRICS_API_KEY,");
    expect(code).toContain(`trackingKey: "${KEY}",`);
    expect(code).toContain(`api: "https://ingest.example.com",`);
    expect(code).toContain("await openMetrics.shutdown();");
    expect(code).not.toMatch(/om_sk_/);
  });
});
