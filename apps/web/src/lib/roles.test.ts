import { describe, expect, it } from "vitest";
import { roleAccess } from "./roles";

describe("roleAccess", () => {
  it.each([
    ["owner", true, true, true],
    ["admin", true, true, false],
    ["editor", true, false, false],
    ["viewer", false, false, false],
  ])("gives %s analysis %s, site management %s and organization management %s", (role, canEditAnalysis, canManageSite, canManageOrganization) => {
    expect(roleAccess(role)).toEqual({ canEditAnalysis, canManageSite, canManageOrganization });
  });

  it.each([["billing"], [""], [null], [undefined]])("treats %s like a viewer", (role) => {
    expect(roleAccess(role)).toEqual({ canEditAnalysis: false, canManageSite: false, canManageOrganization: false });
  });
});
