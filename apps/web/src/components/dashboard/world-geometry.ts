import "server-only";
import { createHash } from "node:crypto";
import { geoNaturalEarth1, geoPath } from "d3-geo";
import { feature } from "topojson-client";
import type { GeometryCollection, Topology } from "topojson-specification";
import type { Feature, FeatureCollection, Geometry } from "geojson";
import worldData from "world-atlas/countries-110m.json";

/**
 * The world map's country outlines, drawn once per server. They go to the browser as one SVG file it caches
 * (src/app/world-map.svg/route.ts), so a dashboard sends only which country gets which shade, not the outlines.
 */

export const MAP_WIDTH = 560;
export const MAP_HEIGHT = 300;
const ANTARCTICA = "010";

type CountryFeature = Feature<Geometry, { name: string }>;

const topology = worldData as unknown as Topology<{
  countries: GeometryCollection<{ name: string }>;
}>;

const collection = feature(topology, topology.objects.countries) as FeatureCollection<Geometry, { name: string }>;
const features: CountryFeature[] = collection.features.filter((f) => String(f.id) !== ANTARCTICA);

const projection = geoNaturalEarth1().fitSize([MAP_WIDTH, MAP_HEIGHT], { type: "FeatureCollection", features });
// One decimal is a tenth of a map unit, finer than a pixel at the map's size.
const pathFor = geoPath(projection).digits(1);

export interface MapCountry {
  /** The outline's ID in the SVG file. */
  ref: string;
  /**
   * ISO 3166-1 numeric code. A few disputed regions (for example Kosovo) have none in the map data; they are drawn
   * but never matched against shares.
   */
  id?: string;
  name: string;
}

export const mapCountries: readonly MapCountry[] = features.map((f, i) => ({
  ref: `c${i}`,
  id: f.id === undefined ? undefined : String(f.id),
  name: f.properties.name,
}));

/** The outlines as an SVG file of paths, one per country, with the IDs of `mapCountries`. */
export const worldMapSvg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${MAP_WIDTH} ${MAP_HEIGHT}">${features
  .map((f, i) => `<path id="c${i}" d="${pathFor(f) ?? ""}"/>`)
  .join("")}</svg>`;

/** Where the outlines are served, with their hash: a changed map gets a new URL, so browsers can keep the file. */
export const worldMapUrl = `/world-map.svg?v=${createHash("sha256").update(worldMapSvg).digest("hex").slice(0, 12)}`;
