import { worldMapSvg } from "@/components/dashboard/world-geometry";

/**
 * The world map's country outlines (src/components/dashboard/world-geometry.ts). The map links them with their hash
 * in the URL, so the browser keeps the file for good and loads it once, not with every dashboard.
 */
export function GET() {
  return new Response(worldMapSvg, {
    headers: { "Content-Type": "image/svg+xml", "Cache-Control": "public, max-age=31536000, immutable" },
  });
}
