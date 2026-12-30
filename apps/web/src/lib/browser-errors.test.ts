import { afterEach, describe, expect, it, vi } from "vitest";
import { BROWSER_LIMITS, CLIENT_ERRORS_PATH, MAX_REPORTS_PER_PAGE, reportBrowserError, resetReported, toReport } from "./browser-errors";

afterEach(() => resetReported());

function sender() {
  return vi.fn<typeof fetch>(async () => new Response(null, { status: 204 }));
}

describe("toReport", () => {
  it("keeps an error's type, message and stack, cut to the lengths the server accepts", () => {
    const error = new RangeError("m".repeat(BROWSER_LIMITS.message + 10));

    const report = toReport(error, "error");

    expect(report.type).toBe("RangeError");
    expect(report.message).toHaveLength(BROWSER_LIMITS.message);
    expect(report.stack).toContain("RangeError");
  });

  it("reports a thrown value that is not an error as its text", () => {
    expect(toReport("gone", "unhandledrejection")).toEqual({ source: "unhandledrejection", type: "Error", message: "gone" });
  });
});

describe("reportBrowserError", () => {
  it("posts the report as JSON to this site, and the same error once", () => {
    const send = sender();
    const error = new Error("broken");

    reportBrowserError(error, "boundary", send);
    reportBrowserError(error, "boundary", send);

    expect(send).toHaveBeenCalledTimes(1);
    const [url, init] = send.mock.calls[0];
    expect(url).toBe(CLIENT_ERRORS_PATH);
    expect(init).toMatchObject({ method: "POST", keepalive: true, credentials: "same-origin" });
    expect(JSON.parse(String(init?.body))).toMatchObject({ source: "boundary", type: "Error", message: "broken" });
  });

  it(`reports at most ${MAX_REPORTS_PER_PAGE} errors per page`, () => {
    const send = sender();

    for (let i = 0; i < MAX_REPORTS_PER_PAGE + 3; i++) reportBrowserError(new Error(`error ${i}`), "error", send);

    expect(send).toHaveBeenCalledTimes(MAX_REPORTS_PER_PAGE);
  });

  it("never throws when the post fails", async () => {
    const send = vi.fn(async () => {
      throw new TypeError("offline");
    });

    expect(() => reportBrowserError(new Error("x"), "error", send)).not.toThrow();
    await Promise.resolve();
  });
});
