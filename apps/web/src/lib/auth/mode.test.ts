import { describe, expect, it } from "vitest";
import { authMode } from "@/lib/auth/mode";

const zitadel = { AUTH_ZITADEL_ISSUER: "http://localhost:8081", AUTH_ZITADEL_ID: "client", AUTH_ZITADEL_SECRET: "secret" };

describe("authMode", () => {
  it("signs in with the identity provider when it is configured", () => {
    expect(authMode({ ...zitadel })).toBe("oidc");
    expect(authMode({ ...zitadel, API_MOCKING: "enabled" })).toBe("oidc");
  });

  it("uses the example user with the contract fixtures and no identity provider", () => {
    expect(authMode({ API_MOCKING: "enabled" })).toBe("fixtures");
  });

  it("uses the example user when AUTH_MOCKING forces it", () => {
    expect(authMode({ ...zitadel, API_MOCKING: "enabled", AUTH_MOCKING: "enabled" })).toBe("fixtures");
  });

  it("refuses fixture sign-in against a real backend", () => {
    expect(() => authMode({ ...zitadel, AUTH_MOCKING: "enabled" })).toThrow(/requires API_MOCKING/);
  });

  it("refuses to run without sign-in configuration", () => {
    expect(() => authMode({})).toThrow(/Sign-in is not configured/);
    expect(() => authMode({ AUTH_ZITADEL_ISSUER: "http://localhost:8081" })).toThrow(/Sign-in is not configured/);
  });
});
