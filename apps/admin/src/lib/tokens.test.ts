import { describe, expect, it } from "vitest";
import type { Session } from "next-auth";
import { staffJwt, staffSession, usableAccessToken } from "@/lib/tokens";

describe("staff session", () => {
  it("keeps the identity and the access token on sign-in, and nothing else", () => {
    const token = staffJwt({
      token: { sub: "s-1", name: "Grace", email: "grace@staff.test", picture: "x" },
      account: {
        access_token: "at",
        refresh_token: "rt",
        id_token: "it",
        expires_at: 2_000,
        provider: "zitadel",
        type: "oidc",
        providerAccountId: "s-1",
      },
    });

    expect(token).toEqual({ sub: "s-1", name: "Grace", email: "grace@staff.test", accessToken: "at", expiresAt: 2_000 });
  });

  it("shows pages the name and email, never a token", () => {
    const session = staffSession({
      session: { expires: "2026-12-28T20:00:00Z", user: {} } as Session,
      token: { name: "Grace", email: "grace@staff.test", accessToken: "secret" },
    });

    expect(JSON.stringify(session)).not.toContain("secret");
    expect(session.user).toEqual({ name: "Grace", email: "grace@staff.test" });
  });

  it("uses the access token only while it is valid for another 30 seconds", () => {
    expect(usableAccessToken({ accessToken: "at", expiresAt: 1_031 }, 1_000)).toBe("at");
    expect(usableAccessToken({ accessToken: "at", expiresAt: 1_030 }, 1_000)).toBeUndefined();
    expect(usableAccessToken({ expiresAt: 5_000 }, 1_000)).toBeUndefined();
    expect(usableAccessToken(null)).toBeUndefined();
  });
});
