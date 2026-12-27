import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { FilterBar } from "@/components/filters/FilterBar";
import { FilterButton, NoFilters } from "@/components/filters/FilterButton";

// Filter changes reload the page's data in the page transition.
const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

function renderWith(ui: React.ReactNode, filter: string[] = []) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  const query = new URLSearchParams(filter.map((text) => ["filter", text]));
  render(
    <NuqsTestingAdapter searchParams={query} onUrlUpdate={onUrlUpdate}>
      {ui}
    </NuqsTestingAdapter>,
  );
  const lastFilters = () => onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.getAll("filter");
  return { onUrlUpdate, lastFilters };
}

describe("FilterBar", () => {
  it("shows the URL's filters as sentences and leaves out those the stats API would refuse", () => {
    // GIVEN
    renderWith(<FilterBar />, ["country:is:DE", "page:contains:/docs", "nonsense:is:x"]);

    // THEN
    const bar = screen.getByRole("group", { name: "Filters" });
    expect(within(bar).getByText("Country is Germany")).toBeInTheDocument();
    expect(within(bar).getByText("Page contains /docs")).toBeInTheDocument();
    expect(within(bar).queryByText(/nonsense/)).not.toBeInTheDocument();
    expect(within(bar).getByRole("button", { name: "Clear filters" })).toBeInTheDocument();
  });

  it("removes one filter, or all of them, in the page transition", async () => {
    // GIVEN
    const { onUrlUpdate, lastFilters } = renderWith(<FilterBar />, ["country:is:DE", "page:contains:/docs"]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Remove filter: Country is Germany" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(lastFilters()).toEqual(["page:contains:/docs"]);
    expect(pageTransition).toHaveBeenCalled();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Clear filters" }));

    // THEN
    await vi.waitFor(() => expect(lastFilters()).toEqual([]));
  });

  it("adds a filter from the form", async () => {
    // GIVEN
    const { lastFilters } = renderWith(<FilterBar />, ["country:is:DE"]);
    expect(screen.queryByRole("button", { name: "Add filter" })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Add filter" }));
    await userEvent.selectOptions(await screen.findByLabelText("Dimension"), "browser");
    await userEvent.selectOptions(screen.getByLabelText("Condition"), "does_not_contain");
    await userEvent.type(screen.getByLabelText("Value"), "  Edge ");
    await userEvent.click(screen.getByRole("button", { name: "Apply" }));

    // THEN
    await vi.waitFor(() => expect(lastFilters()).toEqual(["country:is:DE", "browser:does_not_contain:Edge"]));
  });

  it("offers no more filters than the stats API accepts", () => {
    // GIVEN
    renderWith(<FilterBar />, ["page:is:/1", "page:is:/2", "page:is:/3", "page:is:/4", "page:is:/5"]);

    // THEN
    expect(screen.queryByRole("button", { name: "Add filter" })).not.toBeInTheDocument();
    expect(screen.getByText("Up to 5 filters at once.")).toBeInTheDocument();
  });
});

describe("FilterButton", () => {
  it("filters by its value, instead of another value of the same dimension", async () => {
    // GIVEN
    const { lastFilters } = renderWith(<FilterButton dimension="country" value="FR" label="France" />, [
      "country:is:DE",
      "country:is_not:US",
      "page:is:/",
    ]);
    const button = screen.getByRole("button", { name: "France" });
    expect(button).toHaveAttribute("title", "Filter by France");

    // WHEN
    await userEvent.click(button);

    // THEN
    await vi.waitFor(() => expect(lastFilters()).toEqual(["country:is_not:US", "page:is:/", "country:is:FR"]));
  });
});

describe("NoFilters", () => {
  it("shows breakdown values as plain text", () => {
    render(
      <NoFilters>
        <FilterButton dimension="country" value="FR" label="France" />
      </NoFilters>,
    );
    expect(screen.getByText("France").tagName).toBe("SPAN");
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});
