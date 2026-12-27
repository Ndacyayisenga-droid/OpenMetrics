import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { LocationPrecisionCard } from "@/components/websites/settings/LocationPrecisionCard";
import { t } from "@/lib/messages";

const actions = vi.hoisted(() => ({ updateLocationPrecision: vi.fn() }));
vi.mock("@/lib/data/exclusion-actions", () => actions);

const option = (label: string) => screen.getByRole("radio", { name: new RegExp(`^${label}`) });

describe("LocationPrecisionCard", () => {
  beforeEach(() => actions.updateLocationPrecision.mockReset());

  it("shows the stored precision among the three, in a labelled group", () => {
    // WHEN
    render(<LocationPrecisionCard siteId="site-1" precision="region" />);

    // THEN
    expect(screen.getByRole("group", { name: t("locationPrecision.title") })).toBeInTheDocument();
    expect(screen.getAllByRole("radio")).toHaveLength(3);
    expect(option(t("locationPrecision.region"))).toBeChecked();
    expect(option(t("locationPrecision.city"))).not.toBeChecked();
  });

  it("saves a choice at once and shows the stored precision", async () => {
    // GIVEN
    actions.updateLocationPrecision.mockResolvedValue({ ok: true, precision: "country" });
    render(<LocationPrecisionCard siteId="site-1" precision="city" />);

    // WHEN
    await userEvent.click(option(t("locationPrecision.country")));

    // THEN
    expect(actions.updateLocationPrecision).toHaveBeenCalledWith("site-1", "country", expect.any(String));
    expect(option(t("locationPrecision.country"))).toBeChecked();
    expect(screen.getByRole("status")).toHaveTextContent(t("locationPrecision.saved"));
  });

  it("keeps the stored precision when saving fails", async () => {
    // GIVEN
    actions.updateLocationPrecision.mockResolvedValue({ ok: false, error: "locationPrecision.saveFailed", keepKey: false });
    render(<LocationPrecisionCard siteId="site-1" precision="city" />);

    // WHEN
    await userEvent.click(option(t("locationPrecision.region")));

    // THEN
    expect(option(t("locationPrecision.city"))).toBeChecked();
    expect(screen.getByRole("status")).toHaveTextContent(t("locationPrecision.saveFailed"));
  });
});
