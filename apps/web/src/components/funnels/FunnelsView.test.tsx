import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { FunnelsView, MAX_FUNNELS, MAX_STEPS } from "@/components/funnels/FunnelsView";
import type { FunnelDef, FunnelsData } from "@/lib/data/types";

const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

const actions = vi.hoisted(() => ({ saveFunnel: vi.fn(), deleteFunnel: vi.fn() }));
vi.mock("@/lib/data/funnel-actions", () => actions);

const SIGNUP: FunnelDef = {
  id: "f-1",
  name: "Signup",
  steps: [
    { type: "pageview", path: "/", eventName: null },
    { type: "pageview", path: "/pricing*", eventName: null },
    { type: "event", path: null, eventName: "signup" },
  ],
};
const CHECKOUT: FunnelDef = {
  id: "f-2",
  name: "Checkout",
  steps: [
    { type: "pageview", path: "/cart", eventName: null },
    { type: "event", path: null, eventName: "purchase" },
  ],
};

const DATA: FunnelsData = {
  range: { from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin" },
  funnels: [CHECKOUT, SIGNUP],
  selected: {
    funnel: SIGNUP,
    steps: [
      { ...SIGNUP.steps[0], visits: 24180, conversionRate: 100, dropOff: 0, dropOffRate: null },
      { ...SIGNUP.steps[1], visits: 5320, conversionRate: 22, dropOff: 18860, dropOffRate: 78 },
      { ...SIGNUP.steps[2], visits: 912, conversionRate: 3.8, dropOff: 4408, dropOffRate: 82.9 },
    ],
  },
};

const EMPTY: FunnelsData = { range: null, funnels: [], selected: null };

function renderView(data: FunnelsData = DATA, siteId: string | null = "site-1", canEdit = true) {
  const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
  render(
    <NuqsTestingAdapter onUrlUpdate={onUrlUpdate}>
      <FunnelsView siteId={siteId} data={data} subtitle="Last 30 days" canEdit={canEdit} />
    </NuqsTestingAdapter>,
  );
  return { lastFunnel: () => onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("funnel") };
}

describe("FunnelsView", () => {
  beforeEach(() => {
    actions.saveFunnel.mockReset().mockResolvedValue({ ok: true, id: "f-new" });
    actions.deleteFunnel.mockReset().mockResolvedValue({ ok: true, id: "f-1" });
  });

  it("shows each step of the selected funnel with its visits, its share of the first step and its drop-off", () => {
    renderView();

    const steps = within(screen.getByRole("list")).getAllByRole("listitem");
    expect(steps).toHaveLength(3);
    expect(steps[0]).toHaveTextContent("Step 1 · Page /");
    expect(steps[0]).toHaveTextContent("24,180 visits");
    expect(steps[0]).not.toHaveTextContent("dropped off");
    expect(steps[1]).toHaveTextContent("Step 2 · Page /pricing*");
    expect(steps[1]).toHaveTextContent("5,320 visits · 22.0% of the first step");
    expect(steps[1]).toHaveTextContent("18,860 dropped off (78.0%)");
    expect(steps[2]).toHaveTextContent("Step 3 · Event signup");
    expect(within(steps[2]).getByRole("progressbar", { name: "Step 3" })).toHaveAttribute("aria-valuenow", "3.8");
    expect(screen.getByText("3.8% of visits that started the funnel completed it.")).toBeInTheDocument();
  });

  it("says so when no visit reached the first step", () => {
    renderView({
      ...DATA,
      selected: {
        funnel: CHECKOUT,
        steps: CHECKOUT.steps.map((step) => ({ ...step, visits: 0, conversionRate: null, dropOff: 0, dropOffRate: null })),
      },
    });

    expect(screen.getByText("No visits reached the first step in this period.")).toBeInTheDocument();
    expect(screen.queryByText(/dropped off/)).not.toBeInTheDocument();
  });

  it("chooses another funnel through the URL", async () => {
    // GIVEN
    const user = userEvent.setup();
    const { lastFunnel } = renderView();

    // WHEN
    await user.click(screen.getByRole("combobox", { name: "Funnel" }));
    await user.click(await screen.findByRole("option", { name: "Checkout" }));

    // THEN
    await vi.waitFor(() => expect(lastFunnel()).toBe("f-2"));
  });

  it("shows an empty state without funnels, and no changes without a site", () => {
    renderView(EMPTY);
    expect(screen.getByText("No funnels yet")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "New funnel" })).toHaveLength(2);
  });

  it("offers no changes without a site", () => {
    renderView(EMPTY, null);
    expect(screen.queryByRole("button", { name: "New funnel" })).not.toBeInTheDocument();
  });

  it("shows viewers the selected funnel without the controls to change it", () => {
    renderView(DATA, "site-1", false);

    expect(screen.getByText("Only owners, admins and editors of the organization can change funnels.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "New funnel" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Edit / })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Delete / })).not.toBeInTheDocument();
  });

  it("shows viewers an empty state without a button to create a funnel", () => {
    renderView(EMPTY, "site-1", false);

    expect(screen.getByText("No funnels yet")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "New funnel" })).not.toBeInTheDocument();
  });

  it(`allows no more than ${MAX_FUNNELS} funnels`, () => {
    renderView({ ...DATA, funnels: Array.from({ length: MAX_FUNNELS }, (_, i) => ({ ...CHECKOUT, id: `f-${i}` })) });

    expect(screen.getByRole("button", { name: "New funnel" })).toBeDisabled();
  });

  it("builds a funnel step by step and shows it once saved", async () => {
    // GIVEN
    const user = userEvent.setup();
    const { lastFunnel } = renderView(EMPTY);

    // WHEN
    await user.click(screen.getAllByRole("button", { name: "New funnel" })[0]);
    const dialog = await screen.findByRole("dialog", { name: "Create a funnel" });
    await user.type(within(dialog).getByRole("textbox", { name: "Funnel name" }), "Docs to signup");
    await user.type(within(dialog).getByRole("textbox", { name: "Step 1: page or event" }), "/docs/*");
    await user.type(within(dialog).getByRole("textbox", { name: "Step 2: page or event" }), "/pricing");
    await user.click(within(dialog).getByRole("button", { name: "Add step" }));
    await user.click(within(dialog).getByRole("combobox", { name: "Step 3 is" }));
    await user.click(await screen.findByRole("option", { name: "A custom event" }));
    await user.type(within(dialog).getByRole("textbox", { name: "Step 3: page or event" }), "signup");
    await user.click(within(dialog).getByRole("button", { name: "Create funnel" }));

    // THEN
    expect(actions.saveFunnel).toHaveBeenCalledWith(
      "site-1",
      null,
      {
        name: "Docs to signup",
        steps: [
          { type: "pageview", target: "/docs/*" },
          { type: "pageview", target: "/pricing" },
          { type: "event", target: "signup" },
        ],
      },
      expect.stringMatching(/.{8,}/),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Funnel saved.");
    await vi.waitFor(() => expect(lastFunnel()).toBe("f-new"));
  });

  it(`keeps between 2 and ${MAX_STEPS} steps`, async () => {
    const user = userEvent.setup();
    renderView(EMPTY);
    await user.click(screen.getAllByRole("button", { name: "New funnel" })[0]);
    const dialog = await screen.findByRole("dialog");

    expect(within(dialog).getByRole("button", { name: "Remove step 1" })).toBeDisabled();
    for (let i = 2; i < MAX_STEPS; i++) await user.click(within(dialog).getByRole("button", { name: "Add step" }));
    expect(within(dialog).getAllByRole("textbox", { name: /^Step \d: page or event$/ })).toHaveLength(MAX_STEPS);
    expect(within(dialog).getByRole("button", { name: "Add step" })).toBeDisabled();

    await user.click(within(dialog).getByRole("button", { name: "Remove step 3" }));
    expect(within(dialog).getAllByRole("textbox", { name: /^Step \d: page or event$/ })).toHaveLength(MAX_STEPS - 1);
  });

  it.each([
    ["", "/a", "/b", "Funnel name", "Give the funnel a name of 1 to 60 characters."],
    ["F", "a", "/b", "Step 1: page or event", "Enter a path that starts with / and has no spaces, for example /pricing."],
    ["F", "/a", "/b c", "Step 2: page or event", "Enter a path that starts with / and has no spaces, for example /pricing."],
  ])("checks the form before sending it (name %j, steps %j and %j)", async (name, first, second, field, error) => {
    // GIVEN
    const user = userEvent.setup();
    renderView(EMPTY);
    await user.click(screen.getAllByRole("button", { name: "New funnel" })[0]);
    const dialog = await screen.findByRole("dialog");

    // WHEN
    if (name) await user.type(within(dialog).getByRole("textbox", { name: "Funnel name" }), name);
    await user.type(within(dialog).getByRole("textbox", { name: "Step 1: page or event" }), first);
    await user.type(within(dialog).getByRole("textbox", { name: "Step 2: page or event" }), second);
    await user.click(within(dialog).getByRole("button", { name: "Create funnel" }));

    // THEN
    expect(within(dialog).getByRole("alert")).toHaveTextContent(error);
    expect(within(dialog).getByRole("textbox", { name: field })).toHaveAttribute("aria-invalid", "true");
    expect(within(dialog).getByRole("textbox", { name: field })).toHaveAccessibleDescription(error);
    expect(actions.saveFunnel).not.toHaveBeenCalled();
  });

  it("refuses pageview as the event of a step", async () => {
    const user = userEvent.setup();
    renderView();
    await user.click(screen.getByRole("button", { name: "Edit funnel: Signup" }));
    const dialog = await screen.findByRole("dialog");

    const target = within(dialog).getByRole("textbox", { name: "Step 3: page or event" });
    await user.clear(target);
    await user.type(target, "pageview");
    await user.click(within(dialog).getByRole("button", { name: "Save funnel" }));

    expect(within(dialog).getByRole("alert")).toHaveTextContent(/other than pageview/);
    expect(target).toHaveAttribute("aria-invalid", "true");
    expect(actions.saveFunnel).not.toHaveBeenCalled();
  });

  it("edits the selected funnel from its current steps", async () => {
    // GIVEN
    const user = userEvent.setup();
    renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Edit funnel: Signup" }));
    const dialog = await screen.findByRole("dialog", { name: "Edit funnel" });
    expect(within(dialog).getByRole("textbox", { name: "Step 2: page or event" })).toHaveValue("/pricing*");
    await user.click(within(dialog).getByRole("button", { name: "Remove step 1" }));
    await user.click(within(dialog).getByRole("button", { name: "Save funnel" }));

    // THEN
    expect(actions.saveFunnel).toHaveBeenCalledWith(
      "site-1",
      "f-1",
      { name: "Signup", steps: [{ type: "pageview", target: "/pricing*" }, { type: "event", target: "signup" }] },
      expect.any(String),
    );
  });

  it("shows the API's refusal on the step it names and keeps the dialog open", async () => {
    // GIVEN
    actions.saveFunnel.mockResolvedValue({ ok: false, error: "goals.eventNameInvalid", field: 2, keepKey: false });
    const user = userEvent.setup();
    renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Edit funnel: Signup" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Save funnel" }));

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent(/event name of 1 to 120/);
    expect(within(dialog).getByRole("textbox", { name: "Step 3: page or event" })).toHaveAttribute("aria-invalid", "true");
  });

  it("reuses the Idempotency-Key only when the API asks for it", async () => {
    // GIVEN
    actions.saveFunnel
      .mockResolvedValueOnce({ ok: false, error: "funnels.saveFailed", keepKey: true })
      .mockResolvedValueOnce({ ok: false, error: "funnels.forbidden", keepKey: false })
      .mockResolvedValueOnce({ ok: true, id: "f-1" });
    const user = userEvent.setup();
    renderView();
    await user.click(screen.getByRole("button", { name: "Edit funnel: Signup" }));
    const dialog = await screen.findByRole("dialog");
    const save = within(dialog).getByRole("button", { name: "Save funnel" });

    // WHEN
    await user.click(save);
    await within(dialog).findByText("The funnel could not be saved. Try again.");
    await user.click(save);
    await within(dialog).findByText("Only owners, admins and editors can change funnels.");
    await user.click(save);

    // THEN
    const keys = actions.saveFunnel.mock.calls.map((call) => call[3]);
    expect(keys[1]).toBe(keys[0]);
    expect(keys[2]).not.toBe(keys[1]);
  });

  it("deletes the selected funnel once confirmed and goes back to the first one", async () => {
    // GIVEN
    const user = userEvent.setup();
    const { lastFunnel } = renderView();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Delete funnel: Signup" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete Signup?" });
    await user.click(within(dialog).getByRole("button", { name: "Delete funnel" }));

    // THEN
    expect(actions.deleteFunnel).toHaveBeenCalledWith("site-1", "f-1", expect.any(String));
    expect(await screen.findByRole("status")).toHaveTextContent("Funnel deleted.");
    await vi.waitFor(() => expect(lastFunnel()).toBeNull());
  });

  it("keeps the confirmation open with the reason when deleting fails", async () => {
    actions.deleteFunnel.mockResolvedValue({ ok: false, error: "funnels.notFound", keepKey: false });
    const user = userEvent.setup();
    renderView();

    await user.click(screen.getByRole("button", { name: "Delete funnel: Signup" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Delete funnel" }));

    expect(await within(dialog).findByRole("alert")).toHaveTextContent("This funnel no longer exists.");
  });
});
