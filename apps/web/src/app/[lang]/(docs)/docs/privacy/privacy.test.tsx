import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import GuaranteesPage from "@/app/[lang]/(docs)/docs/guarantees/page";
import PrivacyPage from "@/app/[lang]/(docs)/docs/privacy/page";

// docs/ARCHITECTURE.md section 15.4 fixes what the public pages may say: the facts below, and no claim that the
// data is anonymous, that Open Metrics is GDPR compliant or that consent is never needed.

const textOf = (element: HTMLElement) => element.textContent!.replace(/\s+/g, " ");

describe("Privacy page", () => {
  it("states what is kept and for how long", async () => {
    const { container } = render(await PrivacyPage());
    const text = textOf(container);

    expect(text).toContain("IP addresses and user agents are used in memory and never stored.");
    expect(text).toContain("deleted within about an hour after the day ends");
    expect(text).toContain("keeps that day's hash until the visit ends");
    expect(text).toContain("Event data is kept for 24 months, then deleted.");
    expect(text).toContain("Location is stored at country level. Region and city are stored only when the server has a city-level database");
    expect(text).toContain("A location is therefore never more precise than a city");
    expect(screen.getByText(/HMAC-SHA256\(salt\[website, local date\], IP address ‖ user agent\)/)).toBeInTheDocument();
    expect(screen.getAllByRole("rowheader").map((cell) => cell.textContent)).toEqual([
      "IP address",
      "User agent",
      "Page address",
      "Referrer",
      "Country, region, city",
      "Visitor hash",
      "Event name, properties, revenue",
    ]);
  });

  it("names the provider that sends the sign-in emails", async () => {
    const text = textOf(render(await PrivacyPage()).container);

    expect(text).toContain("are sent through Brevo (Sendinblue SAS, France), which receives your email address");
    expect(text).toContain("Brevo counts opens and clicks of these emails without linking them to your address.");
  });

  it("makes no compliance or anonymity claim outside the section that disclaims them", async () => {
    const { container } = render(await PrivacyPage());
    const disclaimer = container.querySelector<HTMLElement>("#your-responsibility")!.nextElementSibling as HTMLElement;
    expect(textOf(disclaimer)).toMatch(/^We do not claim that the data is anonymous, that using Open Metrics is “GDPR compliant”/);

    disclaimer.remove();
    const rest = textOf(container);
    for (const claim of [/anonym/i, /\bGDPR\b/, /compliant/i, /no consent/i, /consent[- ]free/i]) {
      expect(rest).not.toMatch(claim);
    }
  });
});

describe("Guarantees page", () => {
  it("states the delivery and deletion promises", async () => {
    const { container } = render(await GuaranteesPage());
    const text = textOf(container);

    expect(text).toContain("202 Accepted");
    expect(text).toContain("503 Service Unavailable");
    expect(text).toContain("15 minutes");
    expect(text).toContain("up to 3 times, after 1, 2 and 4 seconds");
    expect(text).toContain("up to 24 hours");
    expect(text).toContain("deleted from the live databases within 7 days;");
    expect(text).toContain("gone from backups when they expire, within 30 days.");
    expect(text).toContain("24 months after the day they belong to");
  });

  it("makes no compliance or anonymity claim", async () => {
    const { container } = render(await GuaranteesPage());

    for (const claim of [/anonym/i, /\bGDPR\b/, /compliant/i]) expect(textOf(container)).not.toMatch(claim);
  });
});
