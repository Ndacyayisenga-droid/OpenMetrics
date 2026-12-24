import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CopyButton } from "@/components/common/CopyButton";

describe("CopyButton", () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  function setup() {
    // userEvent.setup() installs a clipboard stub on navigator, so spy afterwards.
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const writeText = vi.spyOn(navigator.clipboard, "writeText");
    return { user, writeText };
  }

  it("copies the text to the clipboard", async () => {
    const { user, writeText } = setup();
    render(<CopyButton text="om_pk_123" />);

    await user.click(screen.getByRole("button", { name: "Copy" }));

    expect(writeText).toHaveBeenCalledWith("om_pk_123");
  });

  it("shows a confirmation and resets it after 1.5 seconds", async () => {
    const { user } = setup();
    render(<CopyButton text="om_pk_123" />);

    await user.click(screen.getByRole("button", { name: "Copy" }));
    expect(screen.getByRole("button", { name: "Copied" })).toBeInTheDocument();
    // Announced by screen readers, which may not read out the focused button's new label.
    expect(screen.getByRole("status")).toHaveTextContent("Copied");

    act(() => {
      vi.advanceTimersByTime(1500);
    });
    expect(screen.getByRole("button", { name: "Copy" })).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("");
  });

  it("keeps the original label and logs the error when copying fails", async () => {
    const { user, writeText } = setup();
    writeText.mockRejectedValueOnce(new Error("denied"));
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    render(<CopyButton text="om_pk_123" />);

    await user.click(screen.getByRole("button", { name: "Copy" }));

    expect(screen.getByRole("button", { name: "Copy" })).toBeInTheDocument();
    expect(consoleError).toHaveBeenCalledWith("Copy to clipboard failed", expect.any(Error));
  });
});
