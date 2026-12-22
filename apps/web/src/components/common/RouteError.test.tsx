import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RouteError } from "@/components/common/RouteError";

const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));

describe("RouteError", () => {
  beforeEach(() => {
    vi.spyOn(console, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("shows a friendly message as an alert", () => {
    render(<RouteError error={new Error("boom")} retry={() => {}} />);

    expect(screen.getByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Something went wrong" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Back to dashboard" })).toHaveAttribute("href", "/");
  });

  it("calls retry when the retry button is pressed", async () => {
    const retry = vi.fn();
    render(<RouteError error={new Error("boom")} retry={retry} />);

    await userEvent.click(screen.getByRole("button", { name: "Try again" }));

    expect(retry).toHaveBeenCalledOnce();
  });

  it("offers only signing out to an account that is being deleted", async () => {
    const error = Object.assign(new Error("hidden"), { digest: "om-api:account_disabled:req-1" });
    render(<RouteError error={error} retry={() => {}} />);

    expect(screen.getByRole("heading", { name: "Your account is being deleted" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Try again" })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(logout).toHaveBeenCalledOnce();
  });

  it("never shows the raw error message", () => {
    render(<RouteError error={new Error("database password is hunter2")} retry={() => {}} />);

    expect(screen.queryByText(/hunter2/)).not.toBeInTheDocument();
  });

  it("shows the digest so support can find the server log", () => {
    const error = Object.assign(new Error("hidden"), { digest: "abc123" });
    render(<RouteError error={error} retry={() => {}} />);

    expect(screen.getByText("Error reference: abc123")).toBeInTheDocument();
  });

  it("explains a failed backend call by its reason code and shows the request id", () => {
    // As error.tsx receives it in production: the message replaced, the digest kept.
    const error = Object.assign(new Error("An error occurred in the Server Components render."), { digest: "om-api:forbidden:req-123" });
    render(<RouteError error={error} retry={() => {}} />);

    expect(screen.getByRole("heading", { name: "You don't have access to this" })).toBeInTheDocument();
    expect(screen.getByText(/Ask an owner of your organization/)).toBeInTheDocument();
    expect(screen.getByText("Error reference: req-123")).toBeInTheDocument();
  });

  it("shows the general message for reason codes without their own", () => {
    const error = Object.assign(new Error("hidden"), { digest: "om-api:validation_failed:req-9" });
    render(<RouteError error={error} retry={() => {}} />);

    expect(screen.getByRole("heading", { name: "Something went wrong" })).toBeInTheDocument();
    expect(screen.getByText("Error reference: req-9")).toBeInTheDocument();
  });

  it("handles thrown values that are not Error instances", () => {
    render(<RouteError error="plain string" retry={() => {}} />);

    expect(screen.getByRole("heading", { name: "Something went wrong" })).toBeInTheDocument();
    expect(screen.queryByText(/Error reference/)).not.toBeInTheDocument();
  });

  it("logs the error", () => {
    const error = new Error("boom");
    render(<RouteError error={error} retry={() => {}} />);

    expect(console.error).toHaveBeenCalledWith(error);
  });
});
