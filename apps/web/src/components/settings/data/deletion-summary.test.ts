import { describe, expect, it } from "vitest";
import { deletionSummary } from "@/components/settings/data/deletion-summary";

describe("deletionSummary", () => {
  it("names every criterion of a deletion", () => {
    expect(
      deletionSummary({
        environment: "production",
        event_name: "signup",
        from: "2026-12-01",
        to: "2026-12-03",
        property: { path: "plan", value: "pro" },
      }),
    ).toBe('Deletes events of the production environment, named signup, from Dec 1, 2026 to Dec 3, 2026, whose property plan is "pro".');
  });

  it("says a single day, an open start or an open end in words", () => {
    expect(deletionSummary({ from: "2026-12-19", to: "2026-12-19" })).toBe("Deletes events on Dec 19, 2026.");
    expect(deletionSummary({ from: "2026-12-19" })).toBe("Deletes events from Dec 19, 2026 on.");
    expect(deletionSummary({ to: "2026-12-19" })).toBe("Deletes events up to Dec 19, 2026.");
  });

  it("does not show a property value the API no longer returns", () => {
    expect(deletionSummary({ property: { path: "email", value: null } })).toBe(
      "Deletes events with a value of the property email (no longer shown).",
    );
  });
});
