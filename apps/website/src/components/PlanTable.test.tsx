import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import type { Plan } from "@/lib/plans";
import { describe as describeEntitlement, PlanTable } from "./PlanTable";

const plan = (id: string, name: string, events: number | null, mfa: boolean): Plan => ({
  id,
  name,
  entitlements: {
    events: { included: true, limit: events },
    non_production_events: { included: false, limit: null },
    team_members: { included: true, limit: 3 },
    api_keys: { included: true, limit: 2 },
    shared_links: { included: true, limit: 1 },
    require_mfa: { included: mfa, limit: null },
  },
});

/** The cells of the row whose header is exactly `name`. */
function cells(table: HTMLElement, name: string): (string | null)[] {
  const row = within(table).getByRole("rowheader", { name }).closest("tr") as HTMLElement;
  return within(row).getAllByRole("cell").map((cell) => cell.textContent);
}

describe("PlanTable", () => {
  it("shows every plan side by side with what it includes", () => {
    render(<PlanTable plans={[plan("starter", "Starter", 100000, false), plan("pro", "Pro", null, true)]} />);
    const table = screen.getByRole("table", { name: "What each plan includes" });
    expect(within(table).getByRole("columnheader", { name: "Starter" })).toBeInTheDocument();
    expect(cells(table, "Events per month")).toEqual(["100,000", "Unlimited"]);
    expect(cells(table, "Events per month in other environments")).toEqual(["Not included", "Not included"]);
    expect(cells(table, "Require two-factor sign-in")).toEqual(["Not included", "Included"]);
  });

  it("shows a price row when prices are given", () => {
    render(
      <PlanTable
        plans={[plan("free", "Free", 10000, false), plan("other", "Other", null, true)]}
        caption="Plans and prices"
        prices={{ free: "Free" }}
      />,
    );
    const table = screen.getByRole("table", { name: "Plans and prices" });
    expect(cells(table, "Price per month")).toEqual(["Free", "—"]);
  });

  it("has no price row without prices", () => {
    render(<PlanTable plans={[plan("free", "Free", 10000, false)]} />);
    expect(screen.queryByRole("rowheader", { name: "Price per month" })).not.toBeInTheDocument();
  });

  it("describes an entitlement in words", () => {
    expect(describeEntitlement(undefined, true)).toBe("Not included");
    expect(describeEntitlement({ included: true, limit: 1234 }, true)).toBe("1,234");
    expect(describeEntitlement({ included: true, limit: null }, true)).toBe("Unlimited");
    expect(describeEntitlement({ included: true, limit: null }, false)).toBe("Included");
  });
});
