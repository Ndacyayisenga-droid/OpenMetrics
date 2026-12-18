import { MAP_HEIGHT, MAP_WIDTH, mapCountries, worldMapUrl } from "@/components/dashboard/world-geometry";

/** Deterministic 0..1 value per country, used to give unlisted countries subtle texture. */
function hashShade(id: string): number {
  let h = 0;
  for (const ch of id) h = (h * 31 + ch.charCodeAt(0)) % 997;
  return h / 997;
}

interface WorldMapProps {
  /** Share in percent keyed by ISO 3166-1 numeric code. */
  shares: Record<string, number>;
  label: string;
}

/**
 * Server-rendered choropleth. The outlines are one cached SVG file (world-geometry.ts); the page only says which
 * outline gets which shade, so the geometry is neither in the client bundle nor in every dashboard response.
 */
export function WorldMap({ shares, label }: WorldMapProps) {
  const max = Math.max(...Object.values(shares));

  return (
    <svg viewBox={`0 0 ${MAP_WIDTH} ${MAP_HEIGHT}`} className="h-auto max-h-full w-full" role="img" aria-label={label}>
      <g fill="var(--chart-1)" stroke="#ffffff" strokeWidth={0.5}>
        {mapCountries.map((country) => {
          const share = country.id === undefined ? undefined : shares[country.id];
          const opacity = share !== undefined ? 0.55 + 0.45 * (share / max) : 0.18 + 0.32 * hashShade(country.id ?? country.name);
          return (
            <use key={country.ref} href={`${worldMapUrl}#${country.ref}`} fillOpacity={Number(opacity.toFixed(2))}>
              <title>{share !== undefined ? `${country.name}: ${share}%` : country.name}</title>
            </use>
          );
        })}
      </g>
    </svg>
  );
}
