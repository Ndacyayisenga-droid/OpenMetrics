import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { DntCard } from "@/components/websites/settings/DntCard";
import { t } from "@/lib/messages";

const actions = vi.hoisted(() => ({ updateRespectDnt: vi.fn() }));
vi.mock("@/lib/data/exclusion-actions", () => actions);

const toggle = () => screen.getByRole("switch", { name: t("dnt.label") });

describe("DntCard", () => {
  beforeEach(() => actions.updateRespectDnt.mockReset());

  it("shows the stored setting", () => {
    // WHEN
    render(<DntCard siteId="site-1" respectDnt={false} />);

    // THEN
    expect(toggle()).not.toBeChecked();
    expect(toggle()).toHaveAccessibleDescription(t("dnt.text"));
  });

  it("saves at once and tells the owner to copy the snippet again", async () => {
    // GIVEN
    actions.updateRespectDnt.mockResolvedValue({ ok: true, respectDnt: true });
    render(<DntCard siteId="site-1" respectDnt={false} />);

    // WHEN
    await userEvent.click(toggle());

    // THEN
    expect(actions.updateRespectDnt).toHaveBeenCalledWith("site-1", true, expect.any(String));
    expect(toggle()).toBeChecked();
    expect(screen.getByRole("status")).toHaveTextContent(t("dnt.on"));
  });

  it("turns it off", async () => {
    // GIVEN
    actions.updateRespectDnt.mockResolvedValue({ ok: true, respectDnt: false });
    render(<DntCard siteId="site-1" respectDnt />);

    // WHEN
    await userEvent.click(toggle());

    // THEN
    expect(actions.updateRespectDnt).toHaveBeenCalledWith("site-1", false, expect.any(String));
    expect(toggle()).not.toBeChecked();
    expect(screen.getByRole("status")).toHaveTextContent(t("dnt.off"));
  });

  it("keeps the stored setting when saving fails, and reuses the key for a retry it allows", async () => {
    // GIVEN
    actions.updateRespectDnt.mockResolvedValue({ ok: false, error: "dnt.saveFailed", keepKey: true });
    render(<DntCard siteId="site-1" respectDnt={false} />);

    // WHEN
    await userEvent.click(toggle());
    await userEvent.click(toggle());

    // THEN
    expect(toggle()).not.toBeChecked();
    expect(screen.getByRole("status")).toHaveTextContent(t("dnt.saveFailed"));
    const [first, second] = actions.updateRespectDnt.mock.calls;
    expect(second![2]).toBe(first![2]);
  });
});
