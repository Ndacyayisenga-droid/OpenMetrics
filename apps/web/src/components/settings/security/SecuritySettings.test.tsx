import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SecuritySettings } from "@/components/settings/security/SecuritySettings";
import type { Security } from "@/lib/data/security";

const actions = vi.hoisted(() => ({ setMfaRequirement: vi.fn(), endSession: vi.fn(), endOtherSessions: vi.fn() }));
vi.mock("@/lib/data/security-actions", () => actions);

const SAFARI = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15";
const FIREFOX = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";

const session = (id: string, device: string | null, lastUsed: string): Schemas["Session"] => ({
  id,
  device,
  created_at: "2026-12-01T08:00:00Z",
  last_used_at: lastUsed,
});

const SESSIONS = [
  session("s-laptop", FIREFOX, "2026-12-28T09:00:00Z"),
  session("s-current", SAFARI, "2026-12-27T09:00:00Z"),
  session("s-old", null, "2026-12-10T09:00:00Z"),
];

const security = (overrides: Partial<Security> = {}): Security => ({
  organization: { id: "org-1", name: "Example Ltd", requireMfa: false, canManage: true },
  sessions: SESSIONS,
  currentSessionId: "s-current",
  ...overrides,
});

describe("SecuritySettings", () => {
  beforeEach(() => {
    actions.setMfaRequirement.mockReset();
    actions.endSession.mockReset().mockResolvedValue({ ok: true, value: undefined });
    actions.endOtherSessions.mockReset().mockResolvedValue({ ok: true, value: undefined });
  });

  it("lets an owner require two-factor authentication", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.setMfaRequirement.mockResolvedValue({ ok: true, value: { id: "org-1", require_mfa: true } });
    render(<SecuritySettings security={security()} />);
    const toggle = screen.getByRole("switch", { name: "Require two-factor authentication" });
    expect(toggle).not.toBeChecked();

    // WHEN
    await user.click(toggle);

    // THEN
    await waitFor(() => expect(toggle).toBeChecked());
    expect(actions.setMfaRequirement).toHaveBeenCalledWith("org-1", true, expect.any(String));
    expect(screen.getByText(/Members of Example Ltd without an authenticator app/)).toBeInTheDocument();
  });

  it("explains a refusal and leaves the switch as it was", async () => {
    const user = userEvent.setup();
    actions.setMfaRequirement.mockResolvedValue({ ok: false, error: "security.mfaOwnMissing", keepKey: false });
    render(<SecuritySettings security={security()} />);

    await user.click(screen.getByRole("switch", { name: "Require two-factor authentication" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Set up two-factor authentication for your own account first");
    expect(screen.getByRole("switch", { name: "Require two-factor authentication" })).not.toBeChecked();
  });

  it("only tells other members whether it is required", () => {
    render(<SecuritySettings security={security({ organization: { id: "org-1", name: "Example Ltd", requireMfa: true, canManage: false } })} />);

    expect(screen.queryByRole("switch")).not.toBeInTheDocument();
    expect(screen.getByText("Example Ltd requires two-factor authentication from its members.")).toBeInTheDocument();
  });

  it("lists the sessions with this browser first and no way to sign it out here", () => {
    render(<SecuritySettings security={security()} />);

    const items = within(screen.getByRole("list", { name: "Sessions" })).getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toEqual([
      expect.stringMatching(/^Safari on macOSThis browserLast active Dec 27, 2026 · Signed in Dec 1, 2026$/),
      expect.stringMatching(/^Firefox on Linux.*Sign out$/),
      expect.stringMatching(/^Unknown browser.*Sign out$/),
    ]);
    expect(within(items[0]).queryByRole("button")).not.toBeInTheDocument();
  });

  it("signs out one session and removes it from the list", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SecuritySettings security={security()} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Sign out Firefox on Linux, last active Dec 28, 2026" }));

    // THEN
    await waitFor(() => expect(screen.queryByText("Firefox on Linux")).not.toBeInTheDocument());
    expect(actions.endSession).toHaveBeenCalledWith("s-laptop", expect.any(String));
  });

  it("signs out every other session, keeping this browser's", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SecuritySettings security={security()} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Sign out all other sessions" }));

    // THEN
    expect(await screen.findByText("The other sessions were signed out.")).toBeInTheDocument();
    expect(actions.endOtherSessions).toHaveBeenCalledWith("s-current", expect.any(String));
    expect(within(screen.getByRole("list", { name: "Sessions" })).getAllByRole("listitem")).toHaveLength(1);
    expect(screen.queryByRole("button", { name: "Sign out all other sessions" })).not.toBeInTheDocument();
  });

  it("explains a failed sign-out and keeps the session", async () => {
    const user = userEvent.setup();
    actions.endSession.mockResolvedValue({ ok: false, error: "security.endFailed", keepKey: true });
    render(<SecuritySettings security={security()} />);

    await user.click(screen.getByRole("button", { name: /^Sign out Firefox on Linux/ }));

    expect(await screen.findByRole("alert")).toHaveTextContent("The session couldn't be signed out. Try again.");
    expect(screen.getByText("Firefox on Linux")).toBeInTheDocument();
  });

  it("says when sessions cannot be shown", () => {
    render(<SecuritySettings security={security({ sessions: null, organization: undefined })} />);

    expect(screen.getByText("Sessions can't be shown at the moment.")).toBeInTheDocument();
    expect(screen.queryByText("Two-factor authentication")).not.toBeInTheDocument();
  });
});
