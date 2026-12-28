import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import StatsApiPage from "@/app/[lang]/(docs)/docs/stats-api/page";
import { STATS_OPERATIONS } from "@/components/docs/stats-api";

describe("Stats API page", () => {
  it("lists every endpoint with its path", async () => {
    render(await StatsApiPage());

    const endpoints = screen.getAllByRole("table")[0];
    const paths = within(endpoints).getAllByRole("code").map((cell) => cell.textContent);
    expect(paths).toEqual(STATS_OPERATIONS.map((operation) => operation.path));
  });

  it("explains the scope, the header and the limits", async () => {
    const { container } = render(await StatsApiPage());
    const text = container.textContent!.replace(/\s+/g, " ");

    expect(text).toContain("with the scope stats:read");
    expect(text).toContain("Send the key in the Authorization header, with the scheme Bearer.");
    expect(text).toContain("600 requests per minute for each key.");
    expect(text).toContain("At most 4 requests of one key at the same time");
    expect(screen.getByLabelText("Example response")).toHaveTextContent('"pageviews"');
  });
});
