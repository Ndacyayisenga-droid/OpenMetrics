import type { NextConfig } from "next";
import { DOCS_REDIRECTS } from "./src/lib/docs";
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
  // The tracking script (scripts/tracker.mjs): a release never changes, so browsers and the CDN keep it for a year;
  // the unpinned /om.js changes with every deploy. Both allow CORS, which Subresource Integrity needs across origins.
  async headers() {
    const cors = { key: "Access-Control-Allow-Origin", value: "*" };
    return [
      { source: "/:path*", headers: [...STATIC_SECURITY_HEADERS] },
      { source: "/s/:file", headers: [{ key: "Cache-Control", value: "public, max-age=31536000, immutable" }, cors] },
      { source: "/om.js", headers: [{ key: "Cache-Control", value: "public, max-age=300" }, cors] },
    ];
  },
  // The documentation moved to the documentation site; its former pages here redirect there.
  async redirects() {
    return DOCS_REDIRECTS.map((redirect) => ({ ...redirect, permanent: true }));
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
