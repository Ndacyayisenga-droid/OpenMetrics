import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import type { ChartAnnotation, TrafficPoint } from "@/lib/data/types";

const actions = vi.hoisted(() => ({ addAnnotation: vi.fn(), changeAnnotation: vi.fn(), deleteAnnotation: vi.fn() }));
vi.mock("@/lib/data/annotation-actions", () => actions);

const DAYS: TrafficPoint[] = [
  { date: "2026-12-08", visitors: 1200, pageviews: 3400 },
  { date: "2026-12-09", visitors: 1300, pageviews: 3500 },
  { date: "2026-12-10", visitors: 1100, pageviews: 3000 },
];

const ANNOTATIONS: ChartAnnotation[] = [
  { id: "a0", date: "2026-11-30", text: "Before the range", editable: true },
  { id: "a1", date: "2026-12-09", text: "Release", editable: true },
  { id: "a2", date: "2026-12-09", text: "Campaign", editable: false },
];

const tableRows = () =>
  [...screen.getByRole("table").querySelectorAll("tr")].map((row) => [...row.children].map((cell) => cell.textContent));

async function openMenu(annotations: ChartAnnotation[] = ANNOTATIONS) {
  render(<TrafficOverviewCard data={DAYS} siteId="site-1" annotations={annotations} />);
  await userEvent.click(screen.getByRole("button", { name: /^Annotations/ }));
  return screen.findByRole("heading", { name: "Annotations" });
}

describe("TrafficOverviewCard annotations", () => {
  beforeEach(() => {
    actions.addAnnotation.mockReset();
    actions.changeAnnotation.mockReset();
    actions.deleteAnnotation.mockReset();
  });

  it("adds the annotations of each day to the data table", () => {
    render(<TrafficOverviewCard data={DAYS} siteId="site-1" annotations={ANNOTATIONS} />);

    expect(tableRows()).toEqual([
      ["Date", "Visitors", "Pageviews", "Annotations"],
      ["Dec 8", "1,200", "3,400", ""],
      ["Dec 9", "1,300", "3,500", "Release; Campaign"],
      ["Dec 10", "1,100", "3,000", ""],
    ]);
  });

  it("puts a day's annotations on its first hour in an hourly chart", () => {
    render(
      <TrafficOverviewCard
        data={[
          { date: "2026-12-09", time: "00:00", visitors: 10, pageviews: 20 },
          { date: "2026-12-09", time: "01:00", visitors: 12, pageviews: 22 },
        ]}
        siteId="site-1"
        annotations={ANNOTATIONS}
      />,
    );

    expect(tableRows().map((row) => row.at(-1))).toEqual(["Annotations", "Release; Campaign", ""]);
  });

  it("shows no annotations and no menu without a site, or without annotations in the range", () => {
    const { unmount } = render(<TrafficOverviewCard data={DAYS} annotations={ANNOTATIONS} />);
    expect(screen.queryByRole("button", { name: /^Annotations/ })).not.toBeInTheDocument();
    expect(tableRows()[0]).toEqual(["Date", "Visitors", "Pageviews"]);
    unmount();

    render(<TrafficOverviewCard data={DAYS} siteId="site-1" annotations={[ANNOTATIONS[0]!]} />);
    expect(screen.getByRole("button", { name: "Annotations" })).toBeInTheDocument();
    expect(tableRows()[0]).toEqual(["Date", "Visitors", "Pageviews"]);
  });

  it("lists the annotations of the range, with edit and delete for those the user may change", async () => {
    // WHEN
    const heading = await openMenu();

    // THEN
    expect(screen.getByRole("button", { name: "Annotations (2)" })).toBeInTheDocument();
    const list = within(heading.parentElement!).getAllByRole("listitem");
    expect(list.map((item) => item.textContent)).toEqual(["Dec 9Release", "Dec 9Campaign"]);
    expect(screen.getByRole("button", { name: "Edit annotation: Release" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Delete annotation: Release" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Edit annotation: Campaign" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Delete annotation: Campaign" })).not.toBeInTheDocument();
  });

  it("adds an annotation on the last day of the range by default, with the text trimmed", async () => {
    // GIVEN
    actions.addAnnotation.mockResolvedValue({ ok: true });
    await openMenu([]);
    expect(screen.getByText(/No annotations in this range/)).toBeInTheDocument();
    expect(screen.getByLabelText("Date")).toHaveValue("2026-12-10");

    // WHEN
    await userEvent.type(screen.getByLabelText("Note"), "  New pricing page ");
    await userEvent.click(screen.getByRole("button", { name: "Add annotation" }));

    // THEN
    expect(actions.addAnnotation).toHaveBeenCalledWith("site-1", "2026-12-10", "New pricing page", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Annotation added.");
    expect(screen.getByLabelText("Note")).toHaveValue("");
  });

  it("refuses a note of only spaces without sending it", async () => {
    // GIVEN
    await openMenu([]);

    // WHEN
    await userEvent.type(screen.getByLabelText("Note"), "   ");
    await userEvent.click(screen.getByRole("button", { name: "Add annotation" }));

    // THEN
    expect(actions.addAnnotation).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent("Write a note of 1 to 120 characters.");
  });

  it("changes an annotation's date and text", async () => {
    // GIVEN
    actions.changeAnnotation.mockResolvedValue({ ok: true });
    await openMenu();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Edit annotation: Release" }));
    const dates = screen.getAllByLabelText("Date");
    const notes = screen.getAllByLabelText("Note");
    expect(notes[0]).toHaveValue("Release");
    await userEvent.clear(dates[0]!);
    await userEvent.type(dates[0]!, "2026-12-10");
    await userEvent.clear(notes[0]!);
    await userEvent.type(notes[0]!, "Release 2");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));

    // THEN
    expect(actions.changeAnnotation).toHaveBeenCalledWith("site-1", "a1", "2026-12-10", "Release 2", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Annotation changed.");
    expect(screen.queryByRole("button", { name: "Save" })).not.toBeInTheDocument();
  });

  it("deletes an annotation, and explains a refusal", async () => {
    // GIVEN
    actions.deleteAnnotation.mockResolvedValueOnce({ ok: false, error: "annotations.forbidden", keepKey: false });
    await openMenu();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete annotation: Release" }));

    // THEN
    expect(actions.deleteAnnotation).toHaveBeenCalledWith("site-1", "a1", expect.any(String));
    expect(await screen.findByRole("alert")).toHaveTextContent("You can change and delete only the annotations you added.");
  });
});
