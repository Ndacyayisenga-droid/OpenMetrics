// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { decode, encode } from "next-auth/jwt";
import { proxy } from "@/proxy";
import { resetRefreshes } from "@/lib/auth/tokens";

const SECRET = "test-secret-with-enough-entropy-0123456789";
const COOKIE = "authjs.session-token";
const now = () => Math.floor(Date.now() / 1000);

function request(path: string, cookie?: string) {
  return new NextRequest(new URL(path, "http://localhost:3000"), { headers: cookie ? { cookie } : {} });
}

async function sessionCookie(token: Record<string, unknown>) {
  return `${COOKIE}=${await encode({ token, secret: SECRET, salt: COOKIE })}`;
}

const signedIn = { sub: "user-1", name: "Ada", email: "ada@example.com", accessToken: "access-1", refreshToken: "refresh-1" };

/** The identity provider: discovery, userinfo (the session check) and the token endpoint. */
function idp({
  userinfo = () => Response.json({ sub: "user-1" }),
  token = () => Response.json({ access_token: "access-2", refresh_token: "refresh-2", expires_in: 43200 }),
}: { userinfo?: () => Response | Promise<Response>; token?: () => Response } = {}) {
  return async (url: string) => {
    if (url.endsWith("/.well-known/openid-configuration")) {
      return Response.json({ token_endpoint: "https://idp.test/oauth/v2/token", userinfo_endpoint: "https://idp.test/oidc/v1/userinfo" });
    }
    return url.endsWith("/userinfo") ? userinfo() : token();
  };
}

describe("proxy in fixture mode", () => {
  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "enabled");
    vi.stubEnv("AUTH_ZITADEL_ISSUER", "");
  });
  afterEach(() => vi.unstubAllEnvs());

  it("lets the example user in", async () => {
    const response = await proxy(request("/websites"));
    expect(response.headers.get("location")).toBeNull();
    expect(response.headers.get("x-middleware-rewrite")).toBe("http://localhost:3000/en/websites");
  });

  it("sends a signed-out browser to the sign-in page", async () => {
    const response = await proxy(request("/websites", "om_fixtures_signed_out=1"));
    expect(response.headers.get("location")).toBe("http://localhost:3000/login?callbackUrl=%2Fwebsites");
  });
});

describe("proxy CSRF check", () => {
  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "enabled");
    vi.stubEnv("AUTH_ZITADEL_ISSUER", "");
  });
  afterEach(() => vi.unstubAllEnvs());

  const post = (path: string, headers: Record<string, string>) =>
    new NextRequest(new URL(path, "http://localhost:3000"), { method: "POST", headers });

  it("lets a server action from this site through", async () => {
    const response = await proxy(post("/websites", { origin: "http://localhost:3000", "sec-fetch-site": "same-origin" }));

    expect(response.status).toBe(200);
    expect(response.headers.get("location")).toBeNull();
  });

  it.each([
    ["another site's origin", { origin: "https://evil.example" }],
    ["fetch metadata saying cross-site", { origin: "http://localhost:3000", "sec-fetch-site": "cross-site" }],
    ["a same-site but different origin", { "sec-fetch-site": "same-site" }],
    ["no Origin at all", {}],
  ])("refuses a POST with %s", async (_label, headers) => {
    const response = await proxy(post("/websites", headers));

    expect(response.status).toBe(403);
  });
});

describe("proxy with the identity provider", () => {
  const fetch = vi.fn();

  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "");
    vi.stubEnv("AUTH_MOCKING", "");
    vi.stubEnv("AUTH_URL", "");
    vi.stubEnv("AUTH_SECRET", SECRET);
    vi.stubEnv("AUTH_ZITADEL_ISSUER", "https://idp.test");
    vi.stubEnv("AUTH_ZITADEL_ID", "client");
    vi.stubEnv("AUTH_ZITADEL_SECRET", "s3cret");
    fetch.mockReset();
    fetch.mockImplementation(idp());
    vi.stubGlobal("fetch", fetch);
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    resetRefreshes();
  });

  it("sends a visitor without a session to the sign-in page, remembering the page", async () => {
    const response = await proxy(request("/reports?tab=pages"));
    expect(response.headers.get("location")).toBe("http://localhost:3000/login?callbackUrl=%2Freports%3Ftab%3Dpages");
  });

  it("sends the dashboard itself to the sign-in page without a callback", async () => {
    expect((await proxy(request("/"))).headers.get("location")).toBe("http://localhost:3000/login");
  });

  it("lets anyone open shared dashboards, but not pages that only start like them", async () => {
    for (const path of ["/share", "/share/token-1"]) {
      const response = await proxy(request(path));
      expect(response.headers.get("location"), path).toBeNull();
      expect(response.headers.get("x-middleware-rewrite"), path).toBe(`http://localhost:3000/en${path}`);
    }
    expect((await proxy(request("/sharepoint"))).headers.get("location")).toBe("http://localhost:3000/login?callbackUrl=%2Fsharepoint");
  });

  it("ignores a session sent as bearer token instead of a cookie", async () => {
    const value = await encode({ token: { ...signedIn, expiresAt: now() + 3600 }, secret: SECRET, salt: COOKIE });
    const response = await proxy(new NextRequest("http://localhost:3000/", { headers: { authorization: `Bearer ${value}` } }));
    expect(response.headers.get("location")).toBe("http://localhost:3000/login");
  });

  it("lets a valid session checked less than a minute ago through without asking the provider", async () => {
    const cookie = `${await sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() - 30 })}; om_locale=en`;
    const response = await proxy(request("/", cookie));
    expect(response.headers.get("location")).toBeNull();
    expect(response.headers.get("set-cookie")).toBeNull();
    expect(fetch).not.toHaveBeenCalled();
  });

  describe("language", () => {
    const fresh = () => sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() - 30 });
    const withLanguage = (path: string, cookie: string | undefined, acceptLanguage?: string) =>
      new NextRequest(new URL(path, "http://localhost:3000"), {
        headers: { ...(cookie ? { cookie } : {}), ...(acceptLanguage ? { "accept-language": acceptLanguage } : {}) },
      });
    const rewrite = (response: Response) => response.headers.get("x-middleware-rewrite");

    it("renders a page in the language of the cookie, keeping its query", async () => {
      const response = await proxy(withLanguage("/reports?tab=pages", `${await fresh()}; om_locale=de`, "en"));

      expect(rewrite(response)).toBe("http://localhost:3000/de/reports?tab=pages");
      expect(response.headers.get("location")).toBeNull();
    });

    it("renders a public page in the browser's language without a cookie", async () => {
      expect(rewrite(await proxy(withLanguage("/share/token-1", undefined, "de-CH, en;q=0.5")))).toBe("http://localhost:3000/de/share/token-1");
      expect(rewrite(await proxy(withLanguage("/share/token-1", undefined, "fr")))).toBe("http://localhost:3000/en/share/token-1");
    });

    it("copies the signed-in user's language into the cookie once", async () => {
      // GIVEN
      fetch.mockImplementation(async (url: string) =>
        url.endsWith("/api/v1/me") ? Response.json({ locale: "de-DE" }) : idp()(url),
      );

      // WHEN
      const response = await proxy(withLanguage("/settings", await fresh(), "en"));

      // THEN
      const me = fetch.mock.calls.find(([url]) => String(url).endsWith("/api/v1/me"));
      expect(me?.[1]?.headers).toMatchObject({ Authorization: "Bearer access-1" });
      expect(rewrite(response)).toBe("http://localhost:3000/de/settings");
      expect(response.headers.get("set-cookie")).toMatch(/^om_locale=de; .*HttpOnly/i);
    });

    it("falls back to the browser's language when the account cannot be read, and asks again next time", async () => {
      fetch.mockImplementation(async (url: string) =>
        url.endsWith("/api/v1/me") ? new Response("down", { status: 503 }) : idp()(url),
      );

      const response = await proxy(withLanguage("/settings", await fresh(), "de"));

      expect(rewrite(response)).toBe("http://localhost:3000/de/settings");
      expect(response.headers.get("set-cookie") ?? "").not.toContain("om_locale");
    });
  });

  it("checks a session once a minute and stores when it was checked", async () => {
    // WHEN
    const response = await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() - 61 })));

    // THEN
    expect(response.headers.get("location")).toBeNull();
    const userinfo = fetch.mock.calls.find(([url]) => String(url).endsWith("/userinfo"));
    expect(userinfo?.[1]?.headers).toEqual({ Authorization: "Bearer access-1" });
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/token"))).toBe(false);
    const setCookie = response.headers.get("set-cookie") ?? "";
    const stored = await decode({ token: setCookie.split(";")[0].split("=").slice(1).join("="), secret: SECRET, salt: COOKIE });
    expect(stored?.checkedAt).toBeGreaterThanOrEqual(now() - 1);
    expect(stored).toMatchObject({ accessToken: "access-1", refreshToken: "refresh-1" });
  });

  it("checks a session that has never been checked", async () => {
    await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() + 3600 })));
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/userinfo"))).toBe(true);
  });

  it("signs the browser out when the provider says the session has ended", async () => {
    // GIVEN: the session was ended in another browser
    fetch.mockImplementation(idp({ userinfo: () => new Response(null, { status: 401 }) }));

    // WHEN
    const response = await proxy(request("/websites", await sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() - 61 })));

    // THEN
    expect(response.headers.get("location")).toBe("http://localhost:3000/login?callbackUrl=%2Fwebsites&error=SessionExpired");
    expect(response.headers.get("set-cookie")).toMatch(/authjs\.session-token=;/);
  });

  it("keeps the session when the provider cannot be reached", async () => {
    fetch.mockImplementation(idp({ userinfo: () => Promise.reject(new Error("connect ECONNREFUSED")) }));

    const response = await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() - 61 })));

    expect(response.headers.get("location")).toBeNull();
  });

  it("checks the session with the current token before refreshing it", async () => {
    // GIVEN: the session ended, and the token is about to expire
    fetch.mockImplementation(idp({ userinfo: () => new Response(null, { status: 401 }) }));

    // WHEN
    const response = await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() + 30, checkedAt: now() - 10 })));

    // THEN: signed out, and the refresh token was not used
    expect(response.headers.get("location")).toBe("http://localhost:3000/login?error=SessionExpired");
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/token"))).toBe(false);
  });

  it("refreshes an expired token without checking it, because an expired token cannot be checked", async () => {
    fetch.mockImplementation(idp({ userinfo: () => new Response(null, { status: 401 }) }));

    const response = await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() - 10, checkedAt: now() - 3600 })));

    expect(response.headers.get("location")).toBeNull();
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/userinfo"))).toBe(false);
  });

  it("refreshes an access token that is about to expire and stores the new session", async () => {
    // WHEN
    const response = await proxy(request("/websites", await sessionCookie({ ...signedIn, expiresAt: now() + 30 })));

    // THEN
    expect(response.headers.get("location")).toBeNull();
    const setCookie = response.headers.get("set-cookie") ?? "";
    expect(setCookie).toMatch(/^authjs\.session-token=/);
    expect(setCookie).toMatch(/HttpOnly/i);
    expect(setCookie).toMatch(/SameSite=lax/i);
    const stored = await decode({ token: setCookie.split(";")[0].split("=").slice(1).join("="), secret: SECRET, salt: COOKIE });
    expect(stored).toMatchObject({ sub: "user-1", accessToken: "access-2", refreshToken: "refresh-2" });
    // The page rendered for this request already sees the new session.
    expect(response.headers.get("x-middleware-request-cookie") ?? response.headers.get("x-middleware-override-headers")).toBeTruthy();
  });

  it("splits a large refreshed session into chunks and removes the single cookie", async () => {
    // GIVEN: a name long enough that the session no longer fits one cookie.
    const large = { ...signedIn, name: "N".repeat(3000), idToken: "i".repeat(2000), expiresAt: now() + 30 };

    // WHEN
    const response = await proxy(request("/", await sessionCookie(large)));

    // THEN
    const cookies = response.cookies.getAll();
    const chunks = cookies.filter((cookie) => /^authjs\.session-token\.\d+$/.test(cookie.name) && cookie.value);
    expect(chunks.length).toBeGreaterThan(1);
    expect(cookies.find((cookie) => cookie.name === COOKIE)?.value).toBe("");
    const stored = await decode({ token: chunks.map((cookie) => cookie.value).join(""), secret: SECRET, salt: COOKIE });
    expect(stored).toMatchObject({ accessToken: "access-2", name: large.name });
  });

  it("signs the user out when the refresh is refused", async () => {
    fetch.mockImplementation(idp({ token: () => Response.json({ error: "invalid_request" }, { status: 400 }) }));

    const response = await proxy(request("/websites", await sessionCookie({ ...signedIn, expiresAt: now() - 10 })));

    expect(response.headers.get("location")).toBe("http://localhost:3000/login?callbackUrl=%2Fwebsites&error=SessionExpired");
    expect(response.headers.get("set-cookie")).toMatch(/authjs\.session-token=;.*(Max-Age=0|Expires=Thu, 01 Jan 1970)/i);
  });

  it("sends a session whose refresh already failed to the sign-in page", async () => {
    const response = await proxy(request("/", await sessionCookie({ ...signedIn, expiresAt: now() + 3600, error: "RefreshFailed" })));
    expect(response.headers.get("location")).toBe("http://localhost:3000/login?error=SessionExpired");
  });
});

describe("proxy Content Security Policy", () => {
  beforeEach(() => {
    vi.stubEnv("API_MOCKING", "");
    vi.stubEnv("AUTH_SECRET", SECRET);
    vi.stubEnv("AUTH_ZITADEL_ISSUER", "https://auth.example.com/");
    vi.stubEnv("AUTH_ZITADEL_ID", "client");
    vi.stubEnv("AUTH_ZITADEL_SECRET", "s3cret");
  });
  afterEach(() => vi.unstubAllEnvs());

  it("sets the policy on a redirect to the sign-in page, naming the identity provider as form target", async () => {
    const policy = (await proxy(request("/websites"))).headers.get("content-security-policy");
    expect(policy).toContain("form-action 'self' https://auth.example.com;");
    expect(policy).toContain("frame-ancestors 'none'");
  });

  it("sets the policy on the sign-in page without asking for a session", async () => {
    const response = await proxy(request("/login?callbackUrl=%2Fwebsites"));
    expect(response.headers.get("location")).toBeNull();
    expect(response.headers.get("content-security-policy")).toContain("script-src 'self' 'unsafe-inline'");
  });

  it("sets the policy on a page the user may see", async () => {
    const response = await proxy(request("/websites", await sessionCookie({ ...signedIn, expiresAt: now() + 3600, checkedAt: now() })));
    expect(response.headers.get("location")).toBeNull();
    expect(response.headers.get("content-security-policy")).toContain("default-src 'self'");
  });
});

describe("proxy errors", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
  });

  it("reports an error to error tracking without the request, and still fails the request", async () => {
    vi.stubEnv("API_MOCKING", "");
    vi.stubEnv("AUTH_MOCKING", "");
    vi.stubEnv("AUTH_ZITADEL_ISSUER", "");
    vi.stubEnv("ERROR_TRACKING_DSN", "https://key@errors.example.com/3");
    const send = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 200 }));
    vi.stubGlobal("fetch", send);

    await expect(proxy(request("/websites?q=secret-query", "session=secret-cookie"))).rejects.toThrow("Sign-in is not configured");

    expect(send).toHaveBeenCalledOnce();
    const body = String(send.mock.calls[0][1]?.body);
    expect(body).toContain("Sign-in is not configured");
    expect(body).toContain('"route_type":"proxy"');
    expect(body).not.toContain("secret-query");
    expect(body).not.toContain("secret-cookie");
    expect(body).not.toContain("/websites");
  });
});
