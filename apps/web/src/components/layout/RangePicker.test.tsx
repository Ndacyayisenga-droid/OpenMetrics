import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { RangePicker } from "@/components/layout/RangePicker";

// Updates that reload the page's data run in the page transition, which keeps the current page on screen meanwhile.
const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

function renderPicker(searchParams: Record<string, string> = {}) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  render(
    <NuqsTestingAdapter searchParams={searchParams} onUrlUpdate={onUrlUpdate}>
      <RangePicker />
    </NuqsTestingAdapter>,
  );
  return onUrlUpdate;
}

/** The query string of the last URL update. */
const lastQuery = (onUrlUpdate: ReturnType<typeof renderPicker>) => onUrlUpdate.mock.lastCall?.[0].queryString;

async function openCustomDialog() {
  await userEvent.click(screen.getByRole("button", { name: /^Date range:/ }));
  await userEvent.click(await screen.findByRole("menuitemradio", { name: "Custom range…" }));
  return screen.findByRole("dialog", { name: "Custom date range" });
}

function enterDates(from: string, to: string) {
  fireEvent.change(screen.getByLabelText("From"), { target: { value: from } });
  fireEvent.change(screen.getByLabelText("To"), { target: { value: to } });
}

describe("RangePicker", () => {
  it("shows the range of the URL", () => {
    renderPicker({ range: "custom", from: "2026-12-01", to: "2026-12-07" });

    expect(screen.getByRole("button", { name: /^Date range:\s*Dec 1 – Dec 7$/ })).toBeInTheDocument();
  });

  it("shows the default range for a custom range without its dates", () => {
    renderPicker({ range: "custom", from: "2026-12-01" });

    expect(screen.getByRole("button", { name: /^Date range:\s*Last 30 days$/ })).toBeInTheDocument();
  });

  it("offers every preset of the stats API", async () => {
    renderPicker();

    await userEvent.click(screen.getByRole("button", { name: /^Date range:/ }));

    expect((await screen.findAllByRole("menuitemradio")).map((item) => item.textContent)).toEqual([
      "Today",
      "Yesterday",
      "Last 7 days",
      "Last 30 days",
      "Last 90 days",
      "This month",
      "Last month",
      "Custom range…",
    ]);
  });

  it("puts a chosen preset into the URL and drops the dates of a custom range", async () => {
    // GIVEN
    const onUrlUpdate = renderPicker({ range: "custom", from: "2026-12-01", to: "2026-12-07" });

    pageTransition.mockClear();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Date range:/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "Last 7 days" }));

    // THEN
    expect(lastQuery(onUrlUpdate)).toBe("?range=7d");
    expect(pageTransition).toHaveBeenCalled();
  });

  it("leaves the default range out of the URL", async () => {
    // GIVEN
    const onUrlUpdate = renderPicker({ range: "7d" });

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Date range:/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "Last 30 days" }));

    // THEN
    expect(lastQuery(onUrlUpdate)).toBe("");
  });

  it("puts a custom range into the URL once both dates are applied", async () => {
    // GIVEN
    const onUrlUpdate = renderPicker();
    await openCustomDialog();
    expect(onUrlUpdate).not.toHaveBeenCalled();

    // WHEN
    enterDates("2026-12-01", "2026-12-07");
    await userEvent.click(screen.getByRole("button", { name: "Apply" }));

    // THEN
    expect(lastQuery(onUrlUpdate)).toBe("?range=custom&from=2026-12-01&to=2026-12-07");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it.each([
    ["2026-12-08", "2026-12-07", "The start date must be on or before the end date."],
    ["2026-12-01", "2999-01-01", "The end date cannot be after today."],
    ["", "2026-12-07", "Choose a start and an end date."],
  ])("refuses the range from %j to %j", async (from, to, message) => {
    // GIVEN
    const onUrlUpdate = renderPicker();
    await openCustomDialog();

    // WHEN
    enterDates(from, to);
    fireEvent.submit(screen.getByLabelText("From").closest("form")!);

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent(message);
    expect(screen.getByLabelText("To")).toHaveAttribute("aria-describedby", "range-error");
    expect(onUrlUpdate).not.toHaveBeenCalled();
  });

  it("starts the dialog with the custom range of the URL", async () => {
    renderPicker({ range: "custom", from: "2026-12-01", to: "2026-12-07" });

    await openCustomDialog();

    expect(screen.getByLabelText("From")).toHaveValue("2026-12-01");
    expect(screen.getByLabelText("To")).toHaveValue("2026-12-07");
  });
});
