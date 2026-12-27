import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { RetentionCard } from "@/components/settings/RetentionCard";

const actions = vi.hoisted(() => ({ updateRetention: vi.fn() }));
vi.mock("@/lib/data/site-settings-actions", () => actions);

const select = () => screen.getByLabelText("Keep data for");
const save = () => screen.getByRole("button", { name: "Save retention" });

describe("RetentionCard", () => {
  beforeEach(() => actions.updateRetention.mockReset());

  it("shows the stored period and saves nothing until it changes", () => {
    render(<RetentionCard siteId="site-1" months={24} />);

    expect(select()).toHaveValue("24");
    expect(within(select()).getByRole("option", { name: "24 months (default)" })).toBeInTheDocument();
    expect(save()).toBeDisabled();
  });

  it("saves a longer period at once, saying it keeps only the data that still exists", async () => {
    // GIVEN
    actions.updateRetention.mockResolvedValue({ ok: true });
    render(<RetentionCard siteId="site-1" months={3} />);

    // WHEN
    await userEvent.selectOptions(select(), "12");
    expect(screen.getByText("Raising the period keeps only the data that still exists.")).toBeInTheDocument();
    await userEvent.click(save());

    // THEN
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(actions.updateRetention).toHaveBeenCalledWith("site-1", 12, expect.any(String));
    expect(screen.getByRole("status")).toHaveTextContent("Saved.");
  });

  it("asks before a shorter period deletes data, and saves only when confirmed", async () => {
    // GIVEN
    actions.updateRetention.mockResolvedValue({ ok: true });
    render(<RetentionCard siteId="site-1" months={24} />);
    await userEvent.selectOptions(select(), "1");

    // WHEN cancelled
    await userEvent.click(save());
    const dialog = await screen.findByRole("dialog", { name: "Keep data for 1 month?" });
    expect(within(dialog).getByText(/cannot be brought back/)).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));

    // THEN nothing is saved
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(actions.updateRetention).not.toHaveBeenCalled();

    // WHEN confirmed
    await userEvent.click(save());
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Delete older data" }));

    // THEN
    expect(actions.updateRetention).toHaveBeenCalledWith("site-1", 1, expect.any(String));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(save()).toBeDisabled();
  });

  it("explains a failed save", async () => {
    // GIVEN
    actions.updateRetention.mockResolvedValue({ ok: false, fieldErrors: {}, error: "retention.saveFailed", keepKey: true });
    render(<RetentionCard siteId="site-1" months={6} />);

    // WHEN
    await userEvent.selectOptions(select(), "12");
    await userEvent.click(save());

    // THEN
    expect(screen.getByRole("status")).toHaveTextContent("The retention period could not be saved. Try again.");
    expect(save()).toBeEnabled();
  });

  it("is read-only for members who may not change it", () => {
    render(<RetentionCard siteId="site-1" months={6} readOnly />);

    expect(select()).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Save retention" })).not.toBeInTheDocument();
  });
});
