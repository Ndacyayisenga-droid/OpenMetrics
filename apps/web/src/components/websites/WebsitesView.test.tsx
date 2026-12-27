import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { WebsitesView } from "@/components/websites/WebsitesView";
import type { Website } from "@/lib/data/types";

const actions = vi.hoisted(() => ({ addWebsite: vi.fn(), removeWebsite: vi.fn() }));
vi.mock("@/lib/data/site-actions", () => actions);

const shop: Website = {
  id: "site-1",
  label: "shop.example.com",
  environments: ["production"],
  name: "Shop",
  addedOn: "2026-12-01",
  installation: "waiting_for_events",
  eventsThisMonth: 1234,
};

function renderView(
  sites: Website[],
  {
    site,
    onUrlUpdate,
    canAdd = true,
    canRemove = true,
  }: { site?: string; onUrlUpdate?: OnUrlUpdateFunction; canAdd?: boolean; canRemove?: boolean } = {},
) {
  return render(
    <NuqsTestingAdapter searchParams={site ? { site } : {}} onUrlUpdate={onUrlUpdate}>
      <WebsitesView sites={sites} canAdd={canAdd} canRemove={canRemove} />
    </NuqsTestingAdapter>,
  );
}

describe("WebsitesView", () => {
  it("shows the no-websites state with an add button when there are no websites", () => {
    renderView([]);

    expect(screen.getByRole("heading", { name: "No websites yet" })).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "Add Website" }).length).toBeGreaterThan(0);
  });

  it("shows each website with its name, installation status and links that select it, to its setup while it waits", () => {
    renderView([shop, { ...shop, id: "site-2", label: "blog.example.com", name: "blog.example.com", installation: "receiving", eventsThisMonth: null }]);

    expect(screen.queryByRole("heading", { name: "No websites yet" })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "shop.example.com" })).toBeInTheDocument();
    expect(screen.getByText("Waiting for events")).toBeInTheDocument();
    expect(screen.getByText("Receiving events")).toBeInTheDocument();
    expect(screen.getByText(/^Shop ·/)).toHaveTextContent("Shop · Added: Dec 1, 2026 · 1,234 events this month");
    // Usage that could not be read is left out.
    expect(screen.getByText(/^Added:/)).not.toHaveTextContent("events this month");
    // A site still waiting for its first event links to its setup instead of an empty dashboard.
    expect(screen.getByRole("link", { name: "Finish setup" })).toHaveAttribute("href", "/onboarding?site=site-1");
    expect(screen.getAllByRole("link", { name: "View Analytics" }).map((link) => link.getAttribute("href"))).toEqual([
      "/?site=site-2",
    ]);
  });

  it("offers admins adding but not removing", () => {
    renderView([shop], { canRemove: false });

    expect(screen.getAllByRole("button", { name: "Add Website" })).toHaveLength(2);
    expect(screen.queryByRole("button", { name: "More actions for shop.example.com" })).not.toBeInTheDocument();
  });

  it("offers editors and viewers neither adding nor removing", () => {
    renderView([shop], { canAdd: false, canRemove: false });

    expect(screen.getByRole("heading", { name: "shop.example.com" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add Website" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "More actions for shop.example.com" })).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Add Another Website" })).not.toBeInTheDocument();
  });

  it("tells editors and viewers without websites who can add one", () => {
    renderView([], { canAdd: false, canRemove: false });

    expect(screen.getByRole("heading", { name: "No websites yet" })).toBeInTheDocument();
    expect(screen.getByText(/Ask an owner or admin of your organization/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add Website" })).not.toBeInTheDocument();
  });

  it("removes a website after confirmation and clears it from the URL", async () => {
    // GIVEN
    actions.removeWebsite.mockResolvedValue({ ok: true });
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderView([shop], { site: "site-1", onUrlUpdate });

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "More actions for shop.example.com" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove website" }));
    expect(await screen.findByRole("dialog", { name: "Remove shop.example.com?" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Remove website" }));

    // THEN
    expect(actions.removeWebsite).toHaveBeenCalledWith("site-1", expect.stringMatching(/^[0-9a-f-]{36}$/));
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.has("site")).toBe(false);
  });

  it("explains when the role does not allow removing", async () => {
    // GIVEN
    actions.removeWebsite.mockResolvedValue({ ok: false, error: "websitesPage.removeForbidden" });
    renderView([shop]);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "More actions for shop.example.com" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove website" }));
    await userEvent.click(await screen.findByRole("button", { name: "Remove website" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("Only owners of your organization can remove a website.");
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });
});
