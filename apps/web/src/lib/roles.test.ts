import { describe, expect, it } from "vitest";
import { assignableRoles, roleAccess } from "./roles";

describe("roleAccess", () => {
  it.each([
    ["owner", true, true, true, true],
    ["admin", true, true, true, false],
    ["editor", true, false, false, false],
    ["viewer", false, false, false, false],
  ])(
    "gives %s analysis %s, site management %s, member management %s and organization management %s",
    (role, canEditAnalysis, canManageSite, canManageMembers, canManageOrganization) => {
      expect(roleAccess(role)).toEqual({ canEditAnalysis, canManageSite, canManageMembers, canManageOrganization });
    },
  );

  it.each([["billing"], [""], [null], [undefined]])("treats %s like a viewer", (role) => {
    expect(roleAccess(role)).toEqual({
      canEditAnalysis: false,
      canManageSite: false,
      canManageMembers: false,
      canManageOrganization: false,
    });
  });
});

describe("assignableRoles", () => {
  it.each([
    ["owner", ["owner", "admin", "editor", "viewer"]],
    ["admin", ["admin", "editor", "viewer"]],
    ["editor", ["editor", "viewer"]],
    ["viewer", ["viewer"]],
    ["billing", []],
    [undefined, []],
  ])("lets %s give %j", (role, expected) => {
    expect(assignableRoles(role)).toEqual(expected);
  });
});
