import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import SupportPage from "@/app/[lang]/(docs)/docs/support/page";

// docs/support.md is the source: the address, the response times of docs/runbooks.md and how support access works.

const textOf = (element: HTMLElement) => element.textContent!.replace(/\s+/g, " ");

describe("Support page", () => {
  it("gives the support address as a mail link", async () => {
    render(await SupportPage());

    expect(screen.getByRole("heading", { level: 1, name: "Support" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "support@open-metrics.com" })).toHaveAttribute("href", "mailto:support@open-metrics.com");
  });

  it("states the response times honestly", async () => {
    render(await SupportPage());

    expect(screen.getAllByRole("rowheader").map((cell) => cell.textContent)).toEqual([
      "Hours",
      "An outage (event collection, the dashboard or sign-in down)",
      "Anything else",
      "Absences",
    ]);
    const text = textOf(document.body);
    expect(text).toContain("One developer runs Open Metrics.");
    expect(text).toContain("A first answer within 4 working hours");
    expect(text).toContain("A first answer within 2 working days");
    expect(text).toContain("It does not promise a fix by a certain time.");
    expect(text).not.toMatch(/24\/7|around the clock|guarantee/i);
  });

  it("explains that support sees analytics only with an owner's grant, and every look is logged", async () => {
    const { container } = render(await SupportPage());
    const text = textOf(container);

    expect(text).toContain("Support cannot see your analytics unless you allow it.");
    expect(text).toContain("Settings → General → Support access: for one website or all of them, for 1 hour up to 7 days");
    expect(text).toContain("Every look is recorded in your audit log");
    expect(text).toContain("Support never asks for passwords, two-factor codes or API keys.");
    expect(container.querySelector("#access")).not.toBeNull();
  });
});
