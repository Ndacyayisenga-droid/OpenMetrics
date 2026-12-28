import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import GlossaryPage from "@/app/[lang]/(app)/glossary/page";
import { GLOSSARY_IDS } from "@/lib/glossary";

describe("Metric glossary page", () => {
  it("has an entry with an anchor for every glossary ID, holding its term, definition and where it is shown", async () => {
    const { container } = render(await GlossaryPage());

    for (const id of GLOSSARY_IDS) expect(container.querySelector(`#${id}`)).not.toBeNull();
    const visitors = container.querySelector<HTMLElement>("#visitors")!;
    expect(within(visitors).getByRole("term")).toHaveTextContent("Visitors");
    expect(within(visitors).getAllByRole("definition").map((d) => d.textContent)).toEqual([
      "Sum of daily unique visitors over the local dates in the range. A person who visits on three different days counts three times.",
      "Shown on: Dashboard card, traffic chart, Reports → Overview, Live page",
    ]);
  });

  it("links to every entry from the top of the page", async () => {
    render(await GlossaryPage());

    const links = within(screen.getByRole("navigation", { name: "Metrics" })).getAllByRole("link");
    expect(links.map((a) => a.getAttribute("href"))).toEqual(GLOSSARY_IDS.map((id) => `#${id}`));
  });

  it("explains the ground rules, visitor recognition and the limits of visitor counts", async () => {
    render(await GlossaryPage());

    expect(screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent)).toEqual([
      "Definitions",
      "Ground rules",
      "How visitors are recognised",
      "Why “Visitors” and not “Unique visitors”",
      "Known limitations",
    ]);
    expect(screen.getByRole("rowheader", { name: "One person using two browsers or devices counts as two." })).toBeInTheDocument();
    expect(
      screen.getByRole("rowheader", { name: "A visit across midnight splits in two if the service restarted just before or after midnight." }),
    ).toBeInTheDocument();
    expect(screen.getAllByRole("row")).toHaveLength(6);
  });
});
