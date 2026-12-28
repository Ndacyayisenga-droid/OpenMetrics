import { describe, expect, it } from "vitest";
import type { Account, Session } from "next-auth";
import { jwtCallback, sessionCallback } from "@/lib/auth/callbacks";

const account = {
  provider: "zitadel",
  type: "oidc",
  providerAccountId: "user-1",
  access_token: "access-token-value",
  refresh_token: "refresh-token-value",
  id_token: "id-token-value",
  expires_at: 2000,
} as Account;

describe("jwtCallback", () => {
  it("keeps the identity and the tokens at sign-in, and drops the picture", () => {
    const token = jwtCallback({ token: { sub: "user-1", name: "Ada", email: "ada@example.com", picture: "https://x/p.png" }, account });

    expect(token).toEqual({
      sub: "user-1",
      name: "Ada",
      email: "ada@example.com",
      accessToken: "access-token-value",
      refreshToken: "refresh-token-value",
      idToken: "id-token-value",
      expiresAt: 2000,
      sessionId: undefined,
      checkedAt: expect.any(Number),
    });
  });

  it("keeps the session ID of the ID token, and counts the sign-in as a session check", () => {
    // GIVEN: an ID token whose payload has the provider's session ID
    const payload = Buffer.from(JSON.stringify({ sub: "user-1", sid: "301234567890123456" })).toString("base64url");
    const now = Math.floor(Date.now() / 1000);

    // WHEN
    const token = jwtCallback({ token: { sub: "user-1" }, account: { ...account, id_token: `header.${payload}.signature` } });

    // THEN
    expect(token.sessionId).toBe("301234567890123456");
    expect(token.checkedAt).toBeGreaterThanOrEqual(now);
  });

  it("leaves the token unchanged on later requests", () => {
    const token = { sub: "user-1", accessToken: "a", refreshToken: "r", expiresAt: 5 };
    expect(jwtCallback({ token })).toBe(token);
  });
});

describe("sessionCallback", () => {
  const token = { sub: "user-1", name: "Ada", email: "ada@example.com", accessToken: "access-token-value", refreshToken: "refresh-token-value", idToken: "id-token-value", expiresAt: 2000 };
  const session = { expires: "2026-12-21T00:00:00.000Z", user: { name: "Ada", email: "ada@example.com" } } as Session;

  it("shows name, email and expiry, and no token", () => {
    const visible = sessionCallback({ session, token });

    expect(visible).toEqual({ expires: session.expires, user: { name: "Ada", email: "ada@example.com" } });
    expect(JSON.stringify(visible)).not.toMatch(/token-value|accessToken|refreshToken|idToken/);
  });

  it("passes on a failed refresh", () => {
    expect(sessionCallback({ session, token: { ...token, error: "RefreshFailed" } }).error).toBe("RefreshFailed");
  });
});
