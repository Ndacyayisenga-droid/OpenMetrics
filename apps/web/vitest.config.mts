import react from "@vitejs/plugin-react";
import tsconfigPaths from "vite-tsconfig-paths";
import { configDefaults, defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [tsconfigPaths(), react()],
  // `server-only` throws outside React Server Components; in unit tests the modules run in plain Node.
  resolve: { alias: { "server-only": new URL("./vitest.server-only.ts", import.meta.url).pathname } },
  test: {
    environment: "jsdom",
    setupFiles: ["./vitest.setup.ts"],
    // The data layer answers from the mock handlers, as in `pnpm dev`; src/lib/api has its own tests for the real backend.
    env: { API_MOCKING: "enabled" },
    exclude: [...configDefaults.exclude, ".next/**", "e2e/**", "journeys/**"],
  },
});
