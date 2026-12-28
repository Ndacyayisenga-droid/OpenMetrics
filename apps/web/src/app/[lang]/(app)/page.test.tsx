import { describe, expect, it } from "vitest";
import DashboardPage from "@/app/[lang]/(app)/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";

const props = { searchParams: Promise.resolve({}), params: Promise.resolve({ lang: "en" }) };

describe("Dashboard page", () => {
  it("sends an organization without websites to onboarding", async () => {
    server.use(...createHandlers({ listSites: () => ({ data: [], next_cursor: null }) }));

    await expect(DashboardPage(props)).rejects.toMatchObject({ digest: expect.stringContaining(";/onboarding;") });
  });

  it("shows the dashboard when the organization has a website", async () => {
    await expect(DashboardPage(props)).resolves.toBeTruthy();
  });
});
