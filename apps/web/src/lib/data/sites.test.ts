import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getCurrentOrganization, getOrganizations, getTrackingSnippets } from "@/lib/data/sites";
import { cookieJar } from "@/mocks/cookie-jar";
import { ORGANIZATION_COOKIE } from "@/lib/organization-cookie";

// The site of the mock seeds (src/mocks/seeds.ts), which has a production key.
const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

describe("getTrackingSnippets", () => {
  it.each([
    [true, true],
    [false, false],
  ])("adds data-dnt when the site honours Do-Not-Track (%s)", async (respectDnt, expected) => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/privacy", () =>
        HttpResponse.json({ excluded_paths: [], excluded_ip_ranges: [], respect_dnt: respectDnt }),
      ),
    );

    // WHEN
    const snippets = await getTrackingSnippets(SITE);

    // THEN
    expect(snippets?.[0]?.code).toContain("data-key=");
    expect(snippets?.[0]?.code.includes('data-dnt=""')).toBe(expected);
  });

  it("adds the debug build and the first-party proxy's snippet with the site's key", async () => {
    // WHEN
    const snippets = await getTrackingSnippets(SITE);

    // THEN
    const key = snippets?.[0]?.code.match(/data-key="[^"]+"/)?.[0];
    const debug = snippets?.find((snippet) => snippet.id === "debug")?.code;
    const proxy = snippets?.find((snippet) => snippet.id === "proxy")?.code;
    expect(debug, "the debug build's file").toMatch(/src="[^"]*\/s\/om\.debug\.[^"]+\.js"/);
    expect(proxy, "loaded and sent through /m").toMatch(/src="\/m\/s\/om\.[^"]+\.js"[\s\S]*data-api="\/m"/);
    expect(debug).toContain(key);
    expect(proxy).toContain(key);
  });
});

describe("getCurrentOrganization", () => {
  // The organizations of the mock seeds, sorted by name.
  const FIRST = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
  const SECOND = "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f01";

  it("shows the user's first organization until another is chosen", async () => {
    expect((await getCurrentOrganization())?.id).toBe(FIRST);
  });

  it("shows the organization chosen in the switcher", async () => {
    // GIVEN
    cookieJar.set(ORGANIZATION_COOKIE, SECOND);

    // WHEN / THEN
    expect(await getCurrentOrganization()).toMatchObject({ id: SECOND, role: "admin" });
    expect((await getOrganizations()).map(({ id }) => id)).toEqual([FIRST, SECOND]);
  });

  it("falls back to the first for an organization the user is not a member of", async () => {
    // GIVEN
    cookieJar.set(ORGANIZATION_COOKIE, "0193ffff-0000-7000-8000-000000000000");

    // WHEN / THEN
    expect((await getCurrentOrganization())?.id).toBe(FIRST);
  });
});
