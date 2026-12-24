import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // Playwright's generated report and results (git-ignored).
    "playwright-report/**",
    "test-results/**",
    "playwright-report-journeys/**",
    "test-results-journeys/**",
    // The built tracking script, copied by scripts/tracker.mjs (git-ignored).
    "public/om.js",
    "public/s/**",
  ]),
]);

export default eslintConfig;
