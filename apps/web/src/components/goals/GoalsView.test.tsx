import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { GoalsView, MAX_GOALS } from "@/components/goals/GoalsView";
import type { GoalRow } from "@/lib/data/types";

const actions = vi.hoisted(() => ({ saveGoal: vi.fn(), deleteGoal: vi.fn() }));
vi.mock("@/lib/data/goal-actions", () => actions);

const PRICING: GoalRow = {
  id: "g-1",
  name: "Saw pricing",
  type: "pageview",
  path: "/pricing*",
  eventName: null,
  countBy: "visits",
  conversions: 6420,
  total: 48750,
  rate: 13.2,
  change: 12.5,
  revenue: null,
  revenueChange: null,
};
const SIGNUP: GoalRow = {
  id: "g-2",
  name: "Signup",
  type: "event",
  path: null,
  eventName: "signup",
  countBy: "visitors",
  conversions: 0,
  total: 0,
  rate: null,
  change: null,
  revenue: null,
  revenueChange: null,
};

const renderView = (goals: GoalRow[] = [PRICING, SIGNUP], siteId: string | null = "site-1", canEdit = true) =>
  render(<GoalsView siteId={siteId} goals={goals} subtitle="Last 30 days" canEdit={canEdit} />);

describe("GoalsView", () => {
  beforeEach(() => {
    actions.saveGoal.mockReset().mockResolvedValue({ ok: true });
    actions.deleteGoal.mockReset().mockResolvedValue({ ok: true });
  });

  it("lists each goal with what completes it, its conversions and its conversion rate", () => {
    renderView();

    const pricing = screen.getByRole("row", { name: /Saw pricing/ });
    expect(within(pricing).getByText("Page /pricing*")).toBeInTheDocument();
    expect(within(pricing).getByText("Visit")).toBeInTheDocument();
    expect(within(pricing).getByText("6,420")).toBeInTheDocument();
    expect(within(pricing).getByText("13.2%")).toBeInTheDocument();
    expect(within(pricing).getByRole("progressbar", { name: "Saw pricing" })).toBeInTheDocument();
    expect(within(pricing).getByText("13.2%").parentElement).toHaveAttribute("title", "6,420 of 48,750");

    const signup = screen.getByRole("row", { name: /Signup/ });
    expect(within(signup).getByText("Event signup")).toBeInTheDocument();
    expect(within(signup).getByText("Visitor")).toBeInTheDocument();
    expect(within(signup).getByText("No visits")).toBeInTheDocument();
    expect(within(signup).queryByRole("progressbar")).not.toBeInTheDocument();
  });

  it("gives revenue goals' revenue in the reporting currency, in a column only with a revenue goal", () => {
    const purchase: GoalRow = {
      ...SIGNUP,
      id: "g-3",
      name: "Purchase",
      type: "revenue",
      eventName: "purchase",
      revenue: "1234.50",
      revenueChange: -20,
    };
    const { unmount } = render(
      <GoalsView siteId="site-1" goals={[PRICING, purchase]} subtitle="Last 30 days" canEdit currency="EUR" />,
    );

    expect(screen.getByRole("columnheader", { name: "Revenue" })).toBeInTheDocument();
    const row = screen.getByRole("row", { name: /Purchase/ });
    expect(within(row).getByText("€1,234.50")).toBeInTheDocument();
    expect(within(row).getByText(/20/)).toBeInTheDocument();
    unmount();

    render(<GoalsView siteId="site-1" goals={[PRICING, SIGNUP]} subtitle="Last 30 days" canEdit currency="EUR" />);
    expect(screen.queryByRole("columnheader", { name: "Revenue" })).not.toBeInTheDocument();
  });

  it("shows an empty state with its own button to create a goal", () => {
    renderView([]);

    expect(screen.getByText("No goals yet")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "New goal" })).toHaveLength(2);
  });

  it("offers no changes without a site", () => {
    renderView([], null);

    expect(screen.queryByRole("button", { name: "New goal" })).not.toBeInTheDocument();
  });

  it("shows viewers the goals without the controls to change them", () => {
    renderView([PRICING, SIGNUP], "site-1", false);

    expect(screen.getByRole("row", { name: /Saw pricing/ })).toBeInTheDocument();
    expect(screen.getByText("Only owners, admins and editors of the organization can change goals.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "New goal" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Edit / })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Delete / })).not.toBeInTheDocument();
    expect(screen.getAllByRole("columnheader")).toHaveLength(4);
  });

  it("shows viewers an empty state without a button to create a goal", () => {
    renderView([], "site-1", false);

    expect(screen.getByText("No goals yet")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "New goal" })).not.toBeInTheDocument();
  });

  it("says nothing about roles to editors", () => {
    renderView();

    expect(screen.queryByText(/Only owners, admins and editors/)).not.toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /^Edit / })).toHaveLength(2);
  });

  it(`allows no more than ${MAX_GOALS} goals`, () => {
    renderView(Array.from({ length: MAX_GOALS }, (_, i) => ({ ...SIGNUP, id: `g-${i}`, name: `Goal ${i}` })));

    const button = screen.getByRole("button", { name: "New goal" });
    expect(button).toBeDisabled();
    expect(button).toHaveAttribute("title", `A website can have up to ${MAX_GOALS} goals.`);
  });

  it("creates a goal for an event, with an Idempotency-Key, and says it was saved", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView([]);

    // WHEN
    await user.click(screen.getAllByRole("button", { name: "New goal" })[0]);
    const dialog = await screen.findByRole("dialog", { name: "Create a goal" });
    await user.type(within(dialog).getByRole("textbox", { name: "Goal name" }), "Newsletter");
    await user.click(within(dialog).getByRole("combobox", { name: "Completed by" }));
    await user.click(await screen.findByRole("option", { name: "A custom event" }));
    await user.type(within(dialog).getByRole("textbox", { name: "Event name" }), "newsletter_signup");
    await user.click(within(dialog).getByRole("combobox", { name: "Count" }));
    await user.click(await screen.findByRole("option", { name: "Each visitor that completes it, once a day" }));
    await user.click(within(dialog).getByRole("button", { name: "Create goal" }));

    // THEN
    expect(actions.saveGoal).toHaveBeenCalledWith(
      "site-1",
      null,
      { name: "Newsletter", type: "event", target: "newsletter_signup", countBy: "visitors" },
      expect.stringMatching(/.{8,}/),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Goal saved.");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it.each([
    ["", "/pricing", "Goal name", "Give the goal a name of 1 to 60 characters."],
    ["x".repeat(61), "/pricing", "Goal name", "Give the goal a name of 1 to 60 characters."],
    ["Pricing", "pricing", "Page", "Enter a path that starts with / and has no spaces, for example /pricing."],
    ["Pricing", "/pri cing", "Page", "Enter a path that starts with / and has no spaces, for example /pricing."],
  ])("checks the form before sending it (name %j, path %j)", async (name, path, field, message) => {
    // GIVEN
    const user = userEvent.setup();
    renderView([]);
    await user.click(screen.getAllByRole("button", { name: "New goal" })[0]);
    const dialog = await screen.findByRole("dialog");

    // WHEN
    if (name) await user.type(within(dialog).getByRole("textbox", { name: "Goal name" }), name);
    await user.type(within(dialog).getByRole("textbox", { name: "Page" }), path);
    await user.click(within(dialog).getByRole("button", { name: "Create goal" }));

    // THEN
    expect(within(dialog).getByRole("alert")).toHaveTextContent(message);
    expect(within(dialog).getByRole("textbox", { name: field })).toHaveAttribute("aria-invalid", "true");
    expect(within(dialog).getByRole("textbox", { name: field })).toHaveAccessibleDescription(expect.stringContaining(message));
    expect(actions.saveGoal).not.toHaveBeenCalled();
  });

  it("refuses pageview as the name of an event goal", async () => {
    const user = userEvent.setup();
    renderView([SIGNUP]);
    await user.click(screen.getByRole("button", { name: "Edit goal: Signup" }));
    const dialog = await screen.findByRole("dialog");

    const target = within(dialog).getByRole("textbox", { name: "Event name" });
    await user.clear(target);
    await user.type(target, "pageview");
    await user.click(within(dialog).getByRole("button", { name: "Save goal" }));

    expect(within(dialog).getByRole("alert")).toHaveTextContent(/other than pageview/);
    expect(actions.saveGoal).not.toHaveBeenCalled();
  });

  it("edits a goal from its current definition", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Edit goal: Saw pricing" }));
    const dialog = await screen.findByRole("dialog", { name: "Edit goal" });
    const path = within(dialog).getByRole("textbox", { name: "Page" });
    expect(within(dialog).getByRole("textbox", { name: "Goal name" })).toHaveValue("Saw pricing");
    expect(path).toHaveValue("/pricing*");
    await user.clear(path);
    await user.type(path, "/plans");
    await user.click(within(dialog).getByRole("button", { name: "Save goal" }));

    // THEN
    expect(actions.saveGoal).toHaveBeenCalledWith(
      "site-1",
      "g-1",
      { name: "Saw pricing", type: "pageview", target: "/plans", countBy: "visits" },
      expect.any(String),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Goal saved.");
  });

  it("shows the API's refusal on its field and keeps the dialog open", async () => {
    // GIVEN
    actions.saveGoal.mockResolvedValue({ ok: false, error: "goals.conflict", field: "name", keepKey: false });
    const user = userEvent.setup();
    renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Edit goal: Signup" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Save goal" }));

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent(
      `This website already has a goal with this name, or has ${MAX_GOALS} goals.`,
    );
    expect(within(dialog).getByRole("textbox", { name: "Goal name" })).toHaveAttribute("aria-invalid", "true");
    // Behind the modal dialog, so out of the accessibility tree for now.
    expect(screen.getByRole("status", { hidden: true })).toBeEmptyDOMElement();
  });

  it("sends a retry with the same Idempotency-Key when the API asks for it, and a new one otherwise", async () => {
    // GIVEN
    actions.saveGoal
      .mockResolvedValueOnce({ ok: false, error: "goals.saveFailed", keepKey: true })
      .mockResolvedValueOnce({ ok: false, error: "goals.forbidden", keepKey: false })
      .mockResolvedValueOnce({ ok: true });
    const user = userEvent.setup();
    renderView();
    await user.click(screen.getByRole("button", { name: "Edit goal: Signup" }));
    const dialog = await screen.findByRole("dialog");
    const save = within(dialog).getByRole("button", { name: "Save goal" });

    // WHEN
    await user.click(save);
    await within(dialog).findByText("The goal could not be saved. Try again.");
    await user.click(save);
    await within(dialog).findByText("Only owners, admins and editors can change goals.");
    await user.click(save);

    // THEN
    const keys = actions.saveGoal.mock.calls.map((call) => call[3]);
    expect(keys[1]).toBe(keys[0]);
    expect(keys[2]).not.toBe(keys[1]);
  });

  it("deletes a goal once confirmed", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Delete goal: Signup" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete Signup?" });
    await user.click(within(dialog).getByRole("button", { name: "Delete goal" }));

    // THEN
    expect(actions.deleteGoal).toHaveBeenCalledWith("site-1", "g-2", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Goal deleted.");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("keeps the confirmation open with the reason when deleting fails", async () => {
    actions.deleteGoal.mockResolvedValue({ ok: false, error: "goals.notFound", keepKey: false });
    const user = userEvent.setup();
    renderView();

    await user.click(screen.getByRole("button", { name: "Delete goal: Signup" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Delete goal" }));

    expect(await within(dialog).findByRole("alert")).toHaveTextContent("This goal no longer exists.");
  });

  it("does not delete when cancelled", async () => {
    const user = userEvent.setup();
    renderView();

    await user.click(screen.getByRole("button", { name: "Delete goal: Signup" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Cancel" }));

    expect(actions.deleteGoal).not.toHaveBeenCalled();
  });
});
