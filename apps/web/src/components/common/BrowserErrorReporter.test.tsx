import { render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetReported } from "@/lib/browser-errors";
import { BrowserErrorReporter } from "./BrowserErrorReporter";

let send: ReturnType<typeof vi.fn>;

beforeEach(() => {
  send = vi.fn(async () => new Response(null, { status: 204 }));
  vi.stubGlobal("fetch", send);
});

afterEach(() => {
  resetReported();
  vi.unstubAllGlobals();
});

function reported() {
  return send.mock.calls.map(([, init]) => JSON.parse(String((init as RequestInit).body)));
}

describe("BrowserErrorReporter", () => {
  it("reports uncaught errors and unhandled rejections, until it is removed", () => {
    const { unmount } = render(<BrowserErrorReporter />);

    window.dispatchEvent(new ErrorEvent("error", { error: new TypeError("broken"), message: "broken" }));
    const rejection = new Event("unhandledrejection") as PromiseRejectionEvent;
    Object.defineProperty(rejection, "reason", { value: new Error("rejected") });
    window.dispatchEvent(rejection);
    unmount();
    window.dispatchEvent(new ErrorEvent("error", { error: new Error("after"), message: "after" }));

    expect(reported()).toMatchObject([
      { source: "error", type: "TypeError", message: "broken" },
      { source: "unhandledrejection", type: "Error", message: "rejected" },
    ]);
  });

  it("ignores error events without an error, such as a failed image load", () => {
    render(<BrowserErrorReporter />);

    window.dispatchEvent(new ErrorEvent("error", { message: "Script error." }));

    expect(send).not.toHaveBeenCalled();
  });
});
