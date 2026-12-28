import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getSecurity } from "@/lib/data/security";

vi.mock("server-only", () => ({}));
const getSessionId = vi.hoisted(() => vi.fn<() => Promise<string | undefined>>());
vi.mock("@/lib/auth/session", () => ({ getSessionId }));

const ORGANIZATION = { id: "org-1", name: "Example Ltd", role: "owner" as const, require_mfa: true, created_at: "2026-12-13T09:00:00Z" };

describe("getSecurity", () => {
  it("loads the sessions and marks this browser's, with the organization's setting", async () => {
    // GIVEN
    getSessionId.mockResolvedValue("301234567890123456");

    // WHEN
    const security = await getSecurity(ORGANIZATION);

    // THEN
    expect(security.organization).toEqual({ id: "org-1", name: "Example Ltd", requireMfa: true, canManage: true });
    expect(security.sessions?.map((session) => session.id)).toEqual(["301234567890123456", "301234567890123457"]);
    expect(security.currentSessionId).toBe("301234567890123456");
  });

  it("lets only owners change the setting", async () => {
    getSessionId.mockResolvedValue(undefined);

    const security = await getSecurity({ ...ORGANIZATION, role: "admin" });

    expect(security.organization?.canManage).toBe(false);
  });

  it("shows no sessions when the backend cannot list them", async () => {
    server.use(
      http.get("*/api/v1/me/sessions", () =>
        HttpResponse.json(
          { type: "https://docs.open-metrics.com/problems/service_unavailable", title: "x", status: 503, code: "service_unavailable", request_id: "t" },
          { status: 503, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    const security = await getSecurity(undefined);

    expect(security).toEqual({ organization: undefined, sessions: null, currentSessionId: undefined });
  });
});
