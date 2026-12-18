import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { WorldMap } from "@/components/dashboard/WorldMap";
import { mapCountries, worldMapSvg, worldMapUrl } from "@/components/dashboard/world-geometry";
import { GET } from "@/app/world-map.svg/route";

describe("WorldMap", () => {
  afterEach(() => vi.restoreAllMocks());

  it("renders every country without duplicate React keys", () => {
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    const { container } = render(<WorldMap shares={{ "276": 40, "404": 10 }} label="Visitors by country" />);

    expect(consoleError).not.toHaveBeenCalled();
    expect(screen.getByRole("img", { name: "Visitors by country" })).toBeInTheDocument();
    const titles = [...container.querySelectorAll("use > title")].map((t) => t.textContent);
    expect(titles).toContain("Germany: 40%");
    expect(titles).toContain("Kenya: 10%");
  });

  it("draws regions without a country code and never gives them a share", () => {
    const { container } = render(<WorldMap shares={{ undefined: 99, "276": 40 }} label="Map" />);
    const titles = [...container.querySelectorAll("use > title")].map((t) => t.textContent);

    for (const name of ["Kosovo", "Somaliland", "N. Cyprus"]) expect(titles).toContain(name);
    expect(titles.some((t) => t?.includes("99%"))).toBe(false);
  });

  it("links every country to its outline in the cached SVG file", () => {
    const { container } = render(<WorldMap shares={{ "276": 40 }} label="Map" />);
    const links = [...container.querySelectorAll("use")].map((use) => use.getAttribute("href"));

    expect(links).toHaveLength(mapCountries.length);
    for (const link of links) {
      const [url, ref] = link!.split("#");
      expect(url).toBe(worldMapUrl);
      expect(worldMapSvg).toContain(`<path id="${ref}" d="M`);
    }
    expect(container.querySelector("path")).toBeNull();
  });

  it("shades a listed country by its share and the others lightly", () => {
    const { container } = render(<WorldMap shares={{ "276": 40, "404": 10 }} label="Map" />);
    const opacity = (name: string) =>
      [...container.querySelectorAll("use")].find((use) => use.textContent?.startsWith(name))?.getAttribute("fill-opacity");

    expect(opacity("Germany")).toBe("1");
    expect(opacity("Kenya")).toBe("0.66");
    expect(Number(opacity("France"))).toBeLessThanOrEqual(0.5);
  });
});

describe("the world map's outlines", () => {
  it("are served as an SVG file the browser keeps, under a URL that changes with them", async () => {
    const response = GET();

    expect(response.headers.get("Content-Type")).toBe("image/svg+xml");
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=31536000, immutable");
    expect(await response.text()).toBe(worldMapSvg);
    expect(worldMapUrl).toMatch(/^\/world-map\.svg\?v=[0-9a-f]{12}$/);
  });

  it("have every country once, without Antarctica, with coordinates to one decimal", () => {
    expect(new Set(mapCountries.map((c) => c.ref)).size).toBe(mapCountries.length);
    expect(mapCountries.some((c) => c.name === "Antarctica")).toBe(false);
    expect(worldMapSvg).not.toMatch(/\d\.\d{2}/);
  });
});
