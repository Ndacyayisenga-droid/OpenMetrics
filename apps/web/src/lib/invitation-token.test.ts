import { beforeEach, describe, expect, it } from "vitest";
import { forgetInvitationToken, keepInvitationToken, keptInvitationToken, tokenOf } from "@/lib/invitation-token";

const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";

describe("invitation tokens", () => {
  beforeEach(() => {
    sessionStorage.clear();
    window.history.replaceState(null, "", "/");
  });

  it("reads the token of a fragment", () => {
    expect(tokenOf(`#token=${TOKEN}`)).toBe(TOKEN);
    expect(tokenOf("#other=1")).toBe("");
    expect(tokenOf("")).toBe("");
  });

  it("moves the token out of the address bar into this tab's storage, until it is forgotten", () => {
    // GIVEN
    window.history.replaceState(null, "", `/login?callbackUrl=%2Finvitations%2Faccept#token=${TOKEN}`);

    // WHEN
    const kept = keepInvitationToken();

    // THEN
    expect(kept).toBe(TOKEN);
    expect(window.location.hash).toBe("");
    expect(window.location.search).toBe("?callbackUrl=%2Finvitations%2Faccept");
    expect(keptInvitationToken()).toBe(TOKEN);

    // WHEN back without a fragment
    window.history.replaceState(null, "", "/invitations/accept");

    // THEN the kept token stays
    expect(keepInvitationToken()).toBe("");
    expect(keptInvitationToken()).toBe(TOKEN);

    // WHEN
    forgetInvitationToken();

    // THEN
    expect(keptInvitationToken()).toBe("");
  });
});
