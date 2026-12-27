import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SharePasswordForm } from "@/components/share/SharePasswordForm";

const actions = vi.hoisted(() => ({ unlockSharedDashboard: vi.fn() }));
vi.mock("@/lib/data/shared-link-actions", () => actions);
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

describe("SharePasswordForm", () => {
  beforeEach(() => {
    actions.unlockSharedDashboard.mockReset();
    refresh.mockReset();
  });

  it("opens the dashboard with the right password", async () => {
    // GIVEN
    actions.unlockSharedDashboard.mockResolvedValue({ ok: true });
    const user = userEvent.setup();
    render(<SharePasswordForm token="tok" siteName="example.com" />);
    expect(screen.getByRole("heading", { name: "example.com" })).toBeInTheDocument();

    // WHEN
    await user.type(screen.getByLabelText("Password"), "correct horse");
    await user.click(screen.getByRole("button", { name: "Open dashboard" }));

    // THEN
    await waitFor(() => expect(refresh).toHaveBeenCalledOnce());
    expect(actions.unlockSharedDashboard).toHaveBeenCalledWith("tok", "correct horse");
  });

  it("says a password is wrong and stays", async () => {
    // GIVEN
    actions.unlockSharedDashboard.mockResolvedValue({ ok: false, error: "share.passwordWrong" });
    const user = userEvent.setup();
    render(<SharePasswordForm token="tok" siteName="example.com" />);

    // WHEN
    await user.type(screen.getByLabelText("Password"), "wrong one");
    await user.click(screen.getByRole("button", { name: "Open dashboard" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("The password is wrong.");
    expect(screen.getByLabelText("Password")).toHaveAttribute("aria-invalid", "true");
    expect(refresh).not.toHaveBeenCalled();
  });
});
