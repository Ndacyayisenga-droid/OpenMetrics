import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getAnnotations } from "@/lib/data/annotations";

const failure = (status: number, code: string) =>
  HttpResponse.json(
    { type: "x", title: "x", status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("getAnnotations", () => {
  it("returns the site's annotations with whether the user may change them", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/annotations", () =>
        HttpResponse.json({
          data: [
            { id: "a1", date: "2026-12-09", text: "Release", editable: true, created_at: "2026-12-09T08:30:00Z" },
            { id: "a2", date: "2026-12-11", text: "Campaign", editable: false, created_at: "2026-12-11T14:00:00Z" },
          ],
        }),
      ),
    );

    // WHEN
    const annotations = await getAnnotations("site-annotations-1");

    // THEN
    expect(annotations).toEqual([
      { id: "a1", date: "2026-12-09", text: "Release", editable: true },
      { id: "a2", date: "2026-12-11", text: "Campaign", editable: false },
    ]);
  });

  it("has no annotations without a site", async () => {
    // THEN: the mock API would list the contract's two examples for any site
    expect(await getAnnotations(undefined)).toEqual([]);
  });

  it("has no annotations when the backend cannot read them", async () => {
    // GIVEN
    server.use(http.get("*/api/v1/sites/:site_id/annotations", () => failure(503, "service_unavailable")));

    // THEN
    expect(await getAnnotations("site-annotations-2")).toEqual([]);
  });

  it("fails the page for other errors, such as a blocked account", async () => {
    // GIVEN
    server.use(http.get("*/api/v1/sites/:site_id/annotations", () => failure(403, "account_disabled")));

    // THEN
    await expect(getAnnotations("site-annotations-3")).rejects.toThrow();
  });
});
