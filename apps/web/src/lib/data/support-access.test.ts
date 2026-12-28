import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getSupportAccess } from "@/lib/data/support-access";

vi.mock("server-only", () => ({}));

const ORGANIZATION = { id: "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80", name: "Example Ltd", role: "owner" as const, require_mfa: false, created_at: "2026-12-13T09:00:00Z" };

describe("getSupportAccess", () => {
  it("loads grants, suspensions and sites for owners, who may grant", async () => {
    const support = await getSupportAccess(ORGANIZATION);

    expect(support?.canGrant).toBe(true);
    expect(support?.grants?.length).toBeGreaterThan(0);
    expect(support?.suspensions.length).toBeGreaterThan(0);
    expect(support?.sites.length).toBeGreaterThan(0);
  });

  it("loads no grants for viewers, and lets admins read but not grant", async () => {
    const requested: string[] = [];
    server.use(
      http.get("*/api/v1/organizations/:organization_id/support-access", ({ request }) => {
        requested.push(new URL(request.url).pathname);
        return HttpResponse.json({ data: [] });
      }),
    );

    const viewer = await getSupportAccess({ ...ORGANIZATION, role: "viewer" });
    const admin = await getSupportAccess({ ...ORGANIZATION, role: "admin" });

    expect(viewer?.grants).toBeNull();
    expect(admin?.grants).toEqual([]);
    expect(admin?.canGrant).toBe(false);
    expect(requested).toHaveLength(1);
  });

  it("is undefined without an organization", async () => {
    expect(await getSupportAccess(undefined)).toBeUndefined();
  });
});
