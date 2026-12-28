import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { checkInstallation, recentRejections } from "@/lib/data/onboarding-actions";
import { server } from "@/mocks/node";

describe("checkInstallation", () => {
  it("reads the installation status of the site", async () => {
    expect(await checkInstallation("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toMatchObject({
      status: "receiving",
      first_event_at: "2026-12-10T09:12:40Z",
    });
  });

  it("answers null when the status cannot be read, so the check is tried again", async () => {
    expect(await checkInstallation("0193b9f0-0000-7000-8000-000000000000")).toBeNull();
  });
});

describe("recentRejections", () => {
  const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

  it("asks for the latest rejected events only, and maps them", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/diagnostics", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({
          data: [
            {
              id: "0193b9f0-0000-7000-8000-0000000000d1",
              received_at: "2026-12-13T09:32:00Z",
              environment: "production",
              outcome: "rejected",
              code: "hostname_not_allowed",
              event_index: 0,
              event_id: null,
              event_name: "pageview",
              pointer: "/events/0/url",
              detail: "Not an allowed hostname.",
              payload: "{}",
            },
          ],
          next_cursor: null,
        });
      }),
    );

    // WHEN
    const rejections = await recentRejections(SITE);

    // THEN
    expect(query?.get("outcome")).toBe("rejected");
    expect(query?.get("limit")).toBe("3");
    expect(query?.has("environment")).toBe(false);
    expect(rejections).toEqual([
      { id: "0193b9f0-0000-7000-8000-0000000000d1", receivedAt: "2026-12-13T09:32:00Z", code: "hostname_not_allowed", detail: "Not an allowed hostname." },
    ]);
  });

  it("answers no rejections when they cannot be read", async () => {
    expect(await recentRejections("0193b9f0-0000-7000-8000-000000000000")).toEqual([]);
  });
});
