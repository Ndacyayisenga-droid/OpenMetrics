import { describe, expect, it } from "vitest";
import { checkInstallation } from "@/lib/data/onboarding-actions";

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
