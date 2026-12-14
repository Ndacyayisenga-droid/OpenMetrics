import { afterEach, describe, expect, it, vi } from "vitest";
import { basicCredentials, needsRefresh, refreshTokens, REFRESH_MARGIN_SECONDS, resetRefreshes } from "@/lib/auth/tokens";

const client = (fetch: typeof globalThis.fetch) => ({ tokenEndpoint: "https://idp.test/oauth/v2/token", clientId: "client", clientSecret: "s3cret", fetch });
const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
const token = { sub: "user-1", name: "Ada", email: "ada@example.com", accessToken: "old-access", refreshToken: "old-refresh", expiresAt: 1000 };

afterEach(() => resetRefreshes());

describe("needsRefresh", () => {
  it("refreshes within the margin before expiry and after it", () => {
    expect(needsRefresh({ expiresAt: 1000 }, 1000 - REFRESH_MARGIN_SECONDS - 1)).toBe(false);
    expect(needsRefresh({ expiresAt: 1000 }, 1000 - REFRESH_MARGIN_SECONDS)).toBe(true);
    expect(needsRefresh({ expiresAt: 1000 }, 2000)).toBe(true);
  });

  it("does not refresh a token without expiry", () => {
    expect(needsRefresh({}, 2000)).toBe(false);
  });
});

describe("refreshTokens", () => {
  it("stores the new access and refresh tokens and their expiry", async () => {
    // GIVEN
    const fetch = vi.fn().mockResolvedValue(json(200, { access_token: "new-access", refresh_token: "new-refresh", id_token: "new-id", expires_in: 3600 }));

    // WHEN
    const refreshed = await refreshTokens(token, client(fetch));

    // THEN
    expect(refreshed).toMatchObject({ sub: "user-1", accessToken: "new-access", refreshToken: "new-refresh", idToken: "new-id" });
    expect(refreshed.error).toBeUndefined();
    expect(refreshed.expiresAt).toBeGreaterThan(Date.now() / 1000 + 3500);
    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("https://idp.test/oauth/v2/token");
    expect(init.headers.Authorization).toBe(`Basic ${Buffer.from("client:s3cret").toString("base64")}`);
    expect(String(init.body)).toBe("grant_type=refresh_token&refresh_token=old-refresh");
  });

  it("marks the session as failed when the provider refuses the refresh token", async () => {
    const fetch = vi.fn().mockResolvedValue(json(400, { error: "invalid_request" }));
    expect(await refreshTokens(token, client(fetch))).toMatchObject({ error: "RefreshFailed", accessToken: "old-access" });
  });

  it("marks the session as failed when the provider cannot be reached", async () => {
    const fetch = vi.fn().mockRejectedValue(new TypeError("fetch failed"));
    expect((await refreshTokens(token, client(fetch))).error).toBe("RefreshFailed");
  });

  it("marks the session as failed without a refresh token", async () => {
    const fetch = vi.fn();
    expect((await refreshTokens({ ...token, refreshToken: undefined }, client(fetch))).error).toBe("RefreshFailed");
    expect(fetch).not.toHaveBeenCalled();
  });

  // Zitadel rejects a refresh token once it has been used, so parallel requests must not each use it.
  it("shares one refresh between parallel requests with the same refresh token", async () => {
    const fetch = vi.fn().mockResolvedValue(json(200, { access_token: "new-access", refresh_token: "new-refresh", expires_in: 3600 }));

    const [first, second] = await Promise.all([refreshTokens(token, client(fetch)), refreshTokens(token, client(fetch))]);
    const late = await refreshTokens(token, client(fetch));

    expect(fetch).toHaveBeenCalledTimes(1);
    expect(second).toEqual(first);
    expect(late.accessToken).toBe("new-access");
  });
});

describe("basicCredentials", () => {
  it("form-encodes ID and secret before Base64 (RFC 6749, section 2.3.1)", () => {
    expect(Buffer.from(basicCredentials("a:b", "c d%"), "base64").toString()).toBe("a%3Ab:c+d%25");
  });
});
