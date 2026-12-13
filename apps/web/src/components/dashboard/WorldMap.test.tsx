import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { WorldMap } from "@/components/dashboard/WorldMap";

describe("WorldMap", () => {
  afterEach(() => vi.restoreAllMocks());

  it("renders every country without duplicate React keys", () => {
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    const { container } = render(<WorldMap shares={{ "276": 40, "404": 10 }} label="Visitors by country" />);

    expect(consoleError).not.toHaveBeenCalled();
    expect(screen.getByRole("img", { name: "Visitors by country" })).toBeInTheDocument();
    const titles = [...container.querySelectorAll("path > title")].map((t) => t.textContent);
    expect(titles).toContain("Germany: 40%");
    expect(titles).toContain("Kenya: 10%");
  });

  it("draws regions without a country code and never gives them a share", () => {
    const { container } = render(<WorldMap shares={{ undefined: 99, "276": 40 }} label="Map" />);
    const titles = [...container.querySelectorAll("path > title")].map((t) => t.textContent);

    for (const name of ["Kosovo", "Somaliland", "N. Cyprus"]) expect(titles).toContain(name);
    expect(titles.some((t) => t?.includes("99%"))).toBe(false);
  });
});
