import { defineConfig } from "vitest/config";

export default defineConfig({
  // `DEBUG` is a constant in the builds (scripts/build.mjs). Vitest makes it a global, false by default, so the tests run
  // the regular build's code unless one sets globalThis.DEBUG (test/debug.test.ts).
  define: { DEBUG: "false" },
  test: {
    environment: "jsdom",
  },
});
