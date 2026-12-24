import type { NextConfig } from "next";
import { STATIC_SECURITY_HEADERS } from "./src/lib/security-headers";

const nextConfig: NextConfig = {
  output: "standalone",
  // No X-Powered-By banner.
  poweredByHeader: false,
  // Workspace packages export TypeScript source.
  transpilePackages: ["@openmetrics/api-client"],
  cacheComponents: true,
  partialPrefetching: true,
  experimental: {
    // A page visited in the last minute is shown again from the browser's memory instead of being loaded and drawn
    // anew: no skeleton, no backend calls. The memory is per tab, so it only ever holds this user's pages, and every
    // change the user makes clears it (revalidatePath in the server actions). Stats change by the minute at most, and
    // Visitors now refreshes itself.
    staleTimes: { dynamic: 60 },
  },
  // Security headers on every response; the Content Security Policy is set per request in src/proxy.ts.
  async headers() {
    return [{ source: "/:path*", headers: [...STATIC_SECURITY_HEADERS] }];
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
