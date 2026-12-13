import { geoNaturalEarth1, geoPath } from "d3-geo";
import { feature } from "topojson-client";
import type { GeometryCollection, Topology } from "topojson-specification";
import type { Feature, FeatureCollection, Geometry } from "geojson";
import worldData from "world-atlas/countries-110m.json";

const WIDTH = 560;
const HEIGHT = 300;
const ANTARCTICA = "010";

type CountryFeature = Feature<Geometry, { name: string }>;

const topology = worldData as unknown as Topology<{
  countries: GeometryCollection<{ name: string }>;
}>;

const collection = feature(topology, topology.objects.countries) as FeatureCollection<
  Geometry,
  { name: string }
>;
const countries: CountryFeature[] = collection.features.filter(
  (f) => String(f.id) !== ANTARCTICA,
);

const projection = geoNaturalEarth1().fitSize([WIDTH, HEIGHT], {
  type: "FeatureCollection",
  features: countries,
});
const pathFor = geoPath(projection);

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

/** Server-rendered choropleth; geometry never ships to the client bundle. */
export function WorldMap({ shares, label }: WorldMapProps) {
  const max = Math.max(...Object.values(shares));

  return (
    <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} className="h-auto max-h-full w-full" role="img" aria-label={label}>
      {countries.map((country) => {
        // A few disputed regions (for example Kosovo) have no ISO 3166-1 numeric code in the
        // map data, so they are keyed by name and never matched against shares.
        const id = country.id === undefined ? undefined : String(country.id);
        const key = id ?? country.properties.name;
        const share = id === undefined ? undefined : shares[id];
        const opacity =
          share !== undefined ? 0.55 + 0.45 * (share / max) : 0.18 + 0.32 * hashShade(key);
        return (
          <path
            key={key}
            d={pathFor(country) ?? undefined}
            fill="var(--chart-1)"
            fillOpacity={opacity}
            stroke="#ffffff"
            strokeWidth={0.5}
          >
            <title>{share !== undefined ? `${country.properties.name}: ${share}%` : country.properties.name}</title>
          </path>
        );
      })}
    </svg>
  );
}
