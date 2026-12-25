import type { AnchorHTMLAttributes, MouseEvent } from "react";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import { beforeAll, describe, expect, it, vi } from "vitest";
import { MobileNav } from "@/components/layout/MobileNav";

vi.mock("next/navigation", () => ({ usePathname: () => "/events" }));

// Plain anchor without client-side routing; navigation itself is not under test.
vi.mock("next/link", () => ({
  default: ({ href, onClick, ...props }: AnchorHTMLAttributes<HTMLAnchorElement>) => (
    <a
      href={href}
      onClick={(event: MouseEvent<HTMLAnchorElement>) => {
        event.preventDefault();
        onClick?.(event);
      }}
      {...props}
    />
  ),
}));

beforeAll(() => {
  // jsdom has no matchMedia.
  window.matchMedia = vi.fn().mockImplementation((query: string) => ({
    matches: false,
    media: query,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
});

function renderMenu(site?: string, environment?: string) {
  render(
    <NuqsTestingAdapter searchParams={{ ...(site ? { site } : {}), ...(environment ? { environment } : {}) }}>
      <MobileNav />
    </NuqsTestingAdapter>,
  );
}

async function openMenu(site?: string, environment?: string) {
  const user = userEvent.setup();
  renderMenu(site, environment);
  const trigger = screen.getByRole("button", { name: "Open navigation menu" });
  await user.click(trigger);
  const dialog = await screen.findByRole("dialog", { name: "Navigation" });
  return { user, trigger, dialog };
}

describe("MobileNav", () => {
  it("is closed initially and has an accessible menu button", () => {
    renderMenu();

    expect(screen.getByRole("button", { name: "Open navigation menu" })).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("opens a dialog with all navigation links and marks the current page", async () => {
    const { dialog } = await openMenu();

    const primary = within(dialog).getByRole("navigation", { name: "Primary" });
    expect(within(primary).getAllByRole("link")).toHaveLength(13);
    expect(within(dialog).getByRole("navigation", { name: "Resources" })).toBeInTheDocument();
    expect(within(primary).getByRole("link", { name: "Events" })).toHaveAttribute(
      "aria-current",
      "page",
    );
  });

  it("keeps the selected site in every link", async () => {
    const { dialog } = await openMenu("site-1");

    const primary = within(dialog).getByRole("navigation", { name: "Primary" });
    expect(within(primary).getByRole("link", { name: "Dashboard" })).toHaveAttribute("href", "/?site=site-1");
    expect(within(primary).getByRole("link", { name: "Websites" })).toHaveAttribute("href", "/websites?site=site-1");
  });

  it("keeps the selected environment in every link, and leaves production out", async () => {
    const { dialog } = await openMenu("site-1", "staging");

    const primary = within(dialog).getByRole("navigation", { name: "Primary" });
    expect(within(primary).getByRole("link", { name: "Events" })).toHaveAttribute(
      "href",
      "/events?site=site-1&environment=staging",
    );
  });

  it("moves focus into the dialog", async () => {
    const { dialog } = await openMenu();

    await waitFor(() => expect(dialog).toContainElement(document.activeElement as HTMLElement));
  });

  it("closes when a link is chosen", async () => {
    const { user, dialog } = await openMenu();

    await user.click(within(dialog).getByRole("link", { name: "Goals" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it("closes on Escape and returns focus to the menu button", async () => {
    const { user, trigger } = await openMenu();

    await user.keyboard("{Escape}");

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await waitFor(() => expect(trigger).toHaveFocus());
  });

  it("closes with the close button", async () => {
    const { user, dialog } = await openMenu();

    await user.click(within(dialog).getByRole("button", { name: "Close navigation menu" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });
});
