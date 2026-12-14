import { describe, expect, it } from "vitest";
import { apiErrorDigest, apiErrorMessages, parseApiErrorDigest } from "@/lib/api/errors";

describe("apiErrorDigest and parseApiErrorDigest", () => {
  it("round-trips a reason code and request id", () => {
    const digest = apiErrorDigest("not_found", "0193ba12-0a1b-7c2d");

    expect(digest).toBe("om-api:not_found:0193ba12-0a1b-7c2d");
    expect(parseApiErrorDigest(digest)).toEqual({ code: "not_found", reference: "0193ba12-0a1b-7c2d" });
  });

  it("drops characters that could carry markup or another digest's syntax", () => {
    expect(apiErrorDigest("Not:Found<script>", "a:b <c>/d")).toBe("om-api:otoundscript:abcd");
    expect(apiErrorDigest("", "")).toBe("om-api:unknown:none");
  });

  it("ignores digests that Next.js or anything else made", () => {
    expect(parseApiErrorDigest(undefined)).toBeUndefined();
    expect(parseApiErrorDigest("2417353907")).toBeUndefined();
    expect(parseApiErrorDigest("NEXT_REDIRECT;replace;/login;307;")).toBeUndefined();
    expect(parseApiErrorDigest("om-api:not_found:req 1")).toBeUndefined();
  });
});

describe("apiErrorMessages", () => {
  it("explains the codes a page load can meet", () => {
    expect(apiErrorMessages("forbidden").title).toBe("error.api.forbidden.title");
    expect(apiErrorMessages("service_unavailable")).toEqual(apiErrorMessages("backend_unreachable"));
  });

  it("falls back to the general message for any other code, including object property names", () => {
    for (const code of ["validation_failed", "unknown", "toString", "__proto__"]) {
      expect(apiErrorMessages(code)).toEqual({ title: "error.title", text: "error.text" });
    }
  });
});
