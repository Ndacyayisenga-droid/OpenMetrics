import { describe, expect, it } from "vitest";
import { frameworkGuide, type GuideConfig } from "@/lib/onboarding-guide";
import { FRAMEWORKS } from "@/lib/search-params";

const KEY = "om_pk_test";
const CONFIG: GuideConfig = {
  snippet: { scriptUrl: "https://app.example/s/om.abc.js", integrity: "sha384-xyz", apiUrl: "https://api.example" },
  options: { dnt: true },
  api: "https://api.example",
};

describe("frameworkGuide", () => {
  it.each(FRAMEWORKS)("puts the site's key into every code of the %s guide", (framework) => {
    const guide = frameworkGuide(framework, KEY, CONFIG);

    expect(guide.framework).toBe(framework);
    expect(guide.docs).toMatch(/^\/docs\/installation#/);
    const codes = guide.steps.flatMap((step) => (step.code ? [step.code] : []));
    expect(codes.length).toBeGreaterThan(0);
    for (const code of codes) expect(code).toContain(KEY);
    for (const step of guide.steps) if (step.code) expect(step.codeLabel).toBeTruthy();
  });

  it.each(["html", "react", "next", "vue", "cms"] as const)(
    "starts the %s guide with the script tag, with its integrity hash and the site's settings",
    (framework) => {
      const first = frameworkGuide(framework, KEY, CONFIG).steps[0]!.code!;

      expect(first).toContain("https://app.example/s/om.abc.js");
      expect(first).toContain("sha384-xyz");
      expect(first.toLowerCase()).toContain("dnt");
    },
  );

  it("offers the npm package as the alternative for the frameworks that bundle", () => {
    for (const framework of ["react", "next", "vue"] as const) {
      expect(frameworkGuide(framework, KEY, CONFIG).steps.at(-1)?.code).toContain(`npm install @openmetrics/${framework}`);
    }
  });

  it("sends server events with a secret key from the environment, never in the code", () => {
    const code = frameworkGuide("server", KEY, CONFIG).steps.find((step) => step.code)!.code!;

    expect(code).toContain("@openmetrics/node");
    expect(code).toContain("process.env.OPENMETRICS_API_KEY");
    expect(code).toContain('api: "https://api.example"');
  });
});
