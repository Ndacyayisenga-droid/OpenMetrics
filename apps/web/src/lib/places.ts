const regionNames = new Intl.DisplayNames(["en"], { type: "region" });

/**
 * A country, region or city of the stats API with its country spelled out: "DE" gives "Germany", "Bavaria, DE"
 * gives "Bavaria, Germany" and "Munich, Bavaria, DE" gives "Munich, Bavaria, Germany".
 */
export function placeName(value: string): string {
  const match = /^(?:(.*), )?([A-Z]{2})$/.exec(value);
  if (!match) return value;
  const [, place, code] = match;
  const country = regionNames.of(code) ?? code;
  return place ? `${place}, ${country}` : country;
}
