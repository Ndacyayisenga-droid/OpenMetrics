import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { FilterBar } from "@/components/filters/FilterBar";
import type { SavedSegment } from "@/lib/data/types";

const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

const actions = vi.hoisted(() => ({ saveSegment: vi.fn(), deleteSegment: vi.fn() }));
vi.mock("@/lib/data/segment-actions", () => actions);

const SEGMENTS: SavedSegment[] = [
  { id: "s1", name: "German docs readers", filters: ["country:is:DE", "page:contains:/docs"], deletable: true },
  { id: "s2", name: "Search traffic", filters: ["channel:is:organic_search"], deletable: false },
];

function renderBar(filter: string[] = [], segments: SavedSegment[] = SEGMENTS) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  render(
    <NuqsTestingAdapter searchParams={new URLSearchParams(filter.map((text) => ["filter", text]))} onUrlUpdate={onUrlUpdate}>
      <FilterBar siteId="site-1" segments={segments} />
    </NuqsTestingAdapter>,
  );
  return { lastFilters: () => onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.getAll("filter") };
}

describe("SegmentsMenu", () => {
  beforeEach(() => {
    actions.saveSegment.mockReset();
    actions.deleteSegment.mockReset();
  });

  it("has no segments menu without a site", () => {
    render(
      <NuqsTestingAdapter>
        <FilterBar />
      </NuqsTestingAdapter>,
    );

    expect(screen.queryByRole("button", { name: /Segments/ })).not.toBeInTheDocument();
  });

  it("applies a segment by replacing the filters, and marks the applied one", async () => {
    // GIVEN
    const { lastFilters } = renderBar(["browser:is:Firefox"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));
    const apply = await screen.findByRole("button", { name: "German docs readers" });
    expect(apply).toHaveAttribute("aria-pressed", "false");
    expect(apply).toHaveAttribute("title", "Apply segment: German docs readers");
    expect(within(apply.closest("li")!).getByText("2 filters")).toBeInTheDocument();
    await userEvent.click(apply);

    // THEN
    await vi.waitFor(() => expect(lastFilters()).toEqual(["country:is:DE", "page:contains:/docs"]));
  });

  it("marks the segment whose filters are applied, in any order", async () => {
    // GIVEN
    renderBar(["page:contains:/docs", "country:is:DE"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));

    // THEN
    expect(await screen.findByRole("button", { name: "German docs readers" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    expect(screen.getByRole("button", { name: "Search traffic" })).toHaveAttribute("aria-pressed", "false");
  });

  it("does not mark a segment when more filters are applied than it has", async () => {
    // GIVEN
    renderBar(["country:is:DE", "page:contains:/docs", "browser:is:Firefox"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));

    // THEN
    expect(await screen.findByRole("button", { name: "German docs readers" })).toHaveAttribute("aria-pressed", "false");
  });

  it("offers deleting only the segments the user may delete", async () => {
    // GIVEN
    actions.deleteSegment.mockResolvedValue({ ok: true });
    renderBar();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));
    await userEvent.click(await screen.findByRole("button", { name: "Delete segment: German docs readers" }));

    // THEN
    expect(screen.queryByRole("button", { name: "Delete segment: Search traffic" })).not.toBeInTheDocument();
    expect(actions.deleteSegment).toHaveBeenCalledWith("site-1", "s1", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Segment deleted.");
  });

  it("saves the current filters under a trimmed name", async () => {
    // GIVEN
    actions.saveSegment.mockResolvedValue({ ok: true });
    renderBar(["country:is:DE"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));
    await userEvent.type(await screen.findByLabelText("Segment name"), "  Germany ");
    await userEvent.click(screen.getByRole("button", { name: "Save segment" }));

    // THEN
    expect(actions.saveSegment).toHaveBeenCalledWith("site-1", "Germany", ["country:is:DE"], expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Segment saved.");
    expect(screen.getByLabelText("Segment name")).toHaveValue("");
  });

  it("explains a refused save and keeps the name", async () => {
    // GIVEN
    actions.saveSegment.mockResolvedValue({ ok: false, error: "segments.conflict", keepKey: false });
    renderBar(["country:is:DE"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));
    await userEvent.type(await screen.findByLabelText("Segment name"), "Germany");
    await userEvent.click(screen.getByRole("button", { name: "Save segment" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "This website already has a segment with this name, or has 50 segments.",
    );
    expect(screen.getByLabelText("Segment name")).toHaveValue("Germany");
  });

  it("asks for a name before saving", async () => {
    // GIVEN
    renderBar(["country:is:DE"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments (2)" }));
    await userEvent.type(await screen.findByLabelText("Segment name"), "   ");
    await userEvent.click(screen.getByRole("button", { name: "Save segment" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("Give the segment a name of 1 to 60 characters.");
    expect(actions.saveSegment).not.toHaveBeenCalled();
  });

  it("offers saving only with filters, and explains when there are no segments", async () => {
    // GIVEN
    renderBar([], []);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Segments" }));

    // THEN
    expect(await screen.findByText(/No saved segments yet/)).toBeInTheDocument();
    expect(screen.queryByLabelText("Segment name")).not.toBeInTheDocument();
  });
});
