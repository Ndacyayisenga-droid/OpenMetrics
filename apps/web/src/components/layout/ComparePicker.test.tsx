import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { ComparePicker } from "@/components/layout/ComparePicker";

// Updates that reload the page's data run in the page transition, which keeps the current page on screen meanwhile.
const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

function renderPicker(searchParams: Record<string, string> = {}) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  render(
    <NuqsTestingAdapter searchParams={searchParams} onUrlUpdate={onUrlUpdate}>
      <ComparePicker />
    </NuqsTestingAdapter>,
  );
  return onUrlUpdate;
}

/** The query string of the last URL update. */
const lastQuery = (onUrlUpdate: ReturnType<typeof renderPicker>) => onUrlUpdate.mock.lastCall?.[0].queryString;

async function choose(name: string) {
  await userEvent.click(screen.getByRole("button", { name: /^Comparison:/ }));
  await userEvent.click(await screen.findByRole("menuitemradio", { name }));
}

describe("ComparePicker", () => {
  it.each([
    [{}, "vs. previous period"],
    [{ compare: "previous_year" }, "vs. previous year"],
    [{ compare: "none" }, "No comparison"],
    [{ compare: "custom", compare_from: "2026-11-01", compare_to: "2026-11-07" }, "Nov 1 – Nov 7"],
    // Without both dates a custom comparison is the default one.
    [{ compare: "custom", compare_from: "2026-11-01" }, "vs. previous period"],
  ])("shows the comparison of the URL %o", (searchParams, label) => {
    renderPicker(searchParams);

    expect(screen.getByRole("button", { name: new RegExp(`^Comparison:\\s*${label}$`) })).toBeInTheDocument();
  });

  it("offers every comparison of the stats API, and none", async () => {
    renderPicker();

    await userEvent.click(screen.getByRole("button", { name: /^Comparison:/ }));

    expect((await screen.findAllByRole("menuitemradio")).map((item) => item.textContent)).toEqual([
      "Previous period",
      "Previous year",
      "Custom period…",
      "No comparison",
    ]);
  });

  it("puts a chosen comparison into the URL and drops the dates of a custom one", async () => {
    // GIVEN
    const onUrlUpdate = renderPicker({ compare: "custom", compare_from: "2026-11-01", compare_to: "2026-11-07" });
    pageTransition.mockClear();

    // WHEN
    await choose("Previous year");

    // THEN
    expect(lastQuery(onUrlUpdate)).toBe("?compare=previous_year");
    expect(pageTransition).toHaveBeenCalled();
  });

  it("leaves the default comparison out of the URL, and keeps no comparison in it", async () => {
    const onUrlUpdate = renderPicker({ compare: "previous_year" });

    await choose("Previous period");
    expect(lastQuery(onUrlUpdate)).toBe("");

    await choose("No comparison");
    expect(lastQuery(onUrlUpdate)).toBe("?compare=none");
  });

  it("puts a custom comparison into the URL once both dates are applied, and refuses them out of order", async () => {
    // GIVEN
    const onUrlUpdate = renderPicker();
    await choose("Custom period…");
    await screen.findByRole("dialog", { name: "Compare with a custom period" });

    // WHEN: out of order first
    fireEvent.change(screen.getByLabelText("From"), { target: { value: "2026-11-08" } });
    fireEvent.change(screen.getByLabelText("To"), { target: { value: "2026-11-07" } });
    fireEvent.submit(screen.getByLabelText("From").closest("form")!);

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("The start date must be on or before the end date.");
    expect(screen.getByLabelText("To")).toHaveAttribute("aria-describedby", "compare-error");
    expect(onUrlUpdate).not.toHaveBeenCalled();

    // WHEN
    fireEvent.change(screen.getByLabelText("From"), { target: { value: "2026-11-01" } });
    await userEvent.click(screen.getByRole("button", { name: "Apply" }));

    // THEN
    expect(lastQuery(onUrlUpdate)).toBe("?compare=custom&compare_from=2026-11-01&compare_to=2026-11-07");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});
