import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getTrackingSnippets } from "@/lib/data/sites";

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
});
