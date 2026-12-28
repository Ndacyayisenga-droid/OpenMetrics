import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { TermsAcceptance } from "@/components/terms/TermsAcceptance";
import type { Legal } from "@/lib/data/types";

const acceptTerms = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/terms-actions", () => ({ acceptTerms }));
const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));
const router = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const links: Legal["links"] = {
  terms: "https://www.example.com/terms",
  privacy: "https://www.example.com/privacy",
  dpa: "https://www.example.com/dpa",
  subprocessors: "https://www.example.com/subprocessors",
};
const pending: Legal = { terms: { version: "2027-01-15", acceptedAt: null }, links };

describe("the terms of service page", () => {
  beforeEach(() => {
    acceptTerms.mockReset().mockResolvedValue({ ok: true });
    logout.mockReset();
    router.push.mockReset();
    router.refresh.mockReset();
  });

  it("links to the documents in new tabs and names the version", () => {
    render(<TermsAcceptance legal={pending} />);

    expect(screen.getByRole("heading", { level: 1, name: "Terms of service" })).toBeInTheDocument();
    expect(screen.getByText(/accept the terms of service \(version 2027-01-15\)/)).toBeInTheDocument();
    for (const [name, href] of [
      [/^Terms of service/, links.terms],
      [/^Privacy policy/, links.privacy],
      [/^Data processing agreement/, links.dpa],
    ] as const) {
      const link = screen.getByRole("link", { name });
      expect(link).toHaveAttribute("href", href);
      expect(link).toHaveAttribute("target", "_blank");
      expect(link).toHaveAttribute("rel", "noopener noreferrer");
    }
  });

  it("needs the box ticked, then records the shown version and opens the dashboard", async () => {
    const user = userEvent.setup();
    render(<TermsAcceptance legal={pending} />);

    await user.click(screen.getByRole("button", { name: "Accept and continue" }));
    expect(acceptTerms).not.toHaveBeenCalled();

    await user.click(screen.getByRole("checkbox", { name: "I have read and accept the terms of service and the privacy policy." }));
    await user.click(screen.getByRole("button", { name: "Accept and continue" }));

    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/"));
    expect(acceptTerms).toHaveBeenCalledWith("2027-01-15");
    expect(router.refresh).toHaveBeenCalled();
  });

  it("says when the terms changed while the page was open", async () => {
    acceptTerms.mockResolvedValue({ ok: false, error: "terms.outdated" });
    const user = userEvent.setup();
    render(<TermsAcceptance legal={pending} />);

    await user.click(screen.getByRole("checkbox"));
    await user.click(screen.getByRole("button", { name: "Accept and continue" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("The terms changed while this page was open.");
    expect(router.push).not.toHaveBeenCalled();
  });

  it("lets the user sign out instead", async () => {
    const user = userEvent.setup();
    render(<TermsAcceptance legal={pending} />);

    await user.click(screen.getByRole("button", { name: "Sign out" }));

    await waitFor(() => expect(logout).toHaveBeenCalled());
    expect(acceptTerms).not.toHaveBeenCalled();
  });

  it("says when the terms are accepted already, without a form", () => {
    render(<TermsAcceptance legal={{ terms: { version: "2027-01-15", acceptedAt: "2027-01-20T08:30:00Z" }, links }} />);

    expect(screen.getByText(/You accepted version 2027-01-15 of the terms of service on Jan 20, 08:30:00 UTC/)).toBeInTheDocument();
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Continue to the dashboard" })).toBeInTheDocument();
  });

  it("says when there are no terms to accept", () => {
    render(<TermsAcceptance legal={{ terms: null, links }} />);

    expect(screen.getByText("Open Metrics has no terms of service for you to accept.")).toBeInTheDocument();
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });
});
