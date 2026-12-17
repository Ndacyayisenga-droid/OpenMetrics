import { describe, expect, it } from "vitest";
import { refreshVisitorsNow } from "@/lib/data/realtime-actions";

describe("refreshVisitorsNow", () => {
  it("reads the visitors now of the site", async () => {
    expect(await refreshVisitorsNow("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toBe(23);
  });

  it("answers null for a site the user cannot read", async () => {
    expect(await refreshVisitorsNow("0193b9f0-0000-7000-8000-000000000000")).toBeNull();
  });
});
