import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { WebsitesView } from "@/components/websites/WebsitesView";
import type { Website } from "@/lib/data/types";

const state = vi.hoisted(() => ({ sites: [] as Website[] }));

vi.mock("@/components/common/SitesProvider", () => ({
  useSites: () => ({ sites: state.sites, selected: "", select: vi.fn(), add: vi.fn(), remove: vi.fn() }),
}));

describe("WebsitesView", () => {
  it("shows the no-websites state with an add button when there are no websites", () => {
    state.sites = [];
    render(<WebsitesView />);

    expect(screen.getByRole("heading", { name: "No websites yet" })).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "Add Website" }).length).toBeGreaterThan(0);
  });

  it("shows the regular add-another card when websites exist", () => {
    state.sites = [
      { domain: "example.com", addedOn: "2026-12-01", events: 10, active: true } as Website,
    ];
    render(<WebsitesView />);

    expect(screen.queryByRole("heading", { name: "No websites yet" })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "example.com" })).toBeInTheDocument();
  });
});
