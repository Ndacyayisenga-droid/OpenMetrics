import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Settings → Team and the invitation page, against the mock API (API_MOCKING=enabled), which answers with the
// contract's examples: Ada Lovelace (the signed-in user's ID) as owner and an editor, one pending and one expired
// invitation. The backend's integration tests cover the rules; the unit tests each refusal.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";
const SIGNED_OUT = "om_fixtures_signed_out";

async function blockingViolations(page: Page): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.describe("Settings → Team", () => {
  test("lists the members and open invitations, without serious axe violations", async ({ page }) => {
    await page.goto("/settings?tab=team");
    await expect(page.getByRole("tab", { name: t("settingsPage.tabTeam") })).toHaveAttribute("aria-selected", "true");
    const members = page.getByRole("list", { name: t("team.membersLabel") }).getByRole("listitem");
    await expect(members).toHaveCount(2);
    await expect(members.first()).toContainText(`Ada Lovelace${t("team.you")}`);
    await expect(members.nth(1).getByRole("combobox", { name: t("team.roleOf", { name: "grace@example.com" }) })).toHaveValue("editor");
    const invitations = page.getByRole("list", { name: t("team.invitationsLabel") }).getByRole("listitem");
    await expect(invitations).toHaveCount(2);
    await expect(invitations.nth(1)).toContainText(t("team.expired"));
    await expect(page.getByText(t("sample.badge"))).toHaveCount(0);
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });

  test("invites someone", async ({ page }) => {
    await page.goto("/settings?tab=team");
    const form = page.getByRole("form", { name: t("team.inviteLabel") });
    // Input before the page has hydrated is lost, so fill and press again until the form answers.
    await expect(async () => {
      await form.getByLabel(t("team.email")).fill("grace@example.com");
      await form.getByLabel(t("team.role")).selectOption("editor");
      await form.getByRole("button", { name: t("team.invite") }).click();
      await expect(form.getByText(t("team.invited"))).toBeVisible({ timeout: 2_000 });
    }).toPass();
  });

  test("removes a member after confirming, with the keyboard", async ({ page }) => {
    await page.goto("/settings?tab=team");
    const remove = page.getByRole("button", { name: `${t("team.remove")} grace@example.com` });
    await remove.focus();
    await page.keyboard.press("Enter");
    const confirm = page.getByRole("group", { name: t("team.confirmRemove", { name: "grace@example.com" }) });
    await confirm.getByRole("button", { name: t("team.remove") }).focus();
    await page.keyboard.press("Enter");
    await expect(confirm).toHaveCount(0);
    await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
  });
});

test.describe("the invitation page", () => {
  test("keeps the link's token through sign-in, then joins, without serious axe violations", async ({ page, context, baseURL }) => {
    // Signed out, the link leads to the sign-in page, which keeps the token from the fragment.
    await context.addCookies([{ name: SIGNED_OUT, value: "1", url: baseURL! }]);
    await page.goto(`/invitations/accept#token=${TOKEN}`);
    await expect(page).toHaveURL(/\/login\?callbackUrl=%2Finvitations%2Faccept$/);
    await expect(page.getByText(t("auth.signIn.invitationText"))).toBeVisible();
    expect(await page.evaluate(() => sessionStorage.getItem("om.invitation"))).toBe(TOKEN);

    // Signed in, the page returns without the fragment and uses the kept token.
    await context.clearCookies({ name: SIGNED_OUT });
    await page.goto("/invitations/accept");
    await expect(page.getByRole("heading", { level: 1, name: t("invitation.title") })).toBeVisible();
    await expect(
      page.getByText(t("invitation.offerBy", { name: "Ada Lovelace", organization: "Example Ltd", role: t("team.role.editor") })),
    ).toBeVisible();
    await expect(page.locator('meta[name="referrer"]')).toHaveAttribute("content", "no-referrer");
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);

    await page.getByRole("button", { name: t("invitation.join", { organization: "Example Ltd" }) }).click();
    await expect(page.getByRole("main").getByRole("status")).toHaveText(
      t("invitation.joined", { organization: "Example Ltd", role: t("team.role.editor") }),
    );
    expect(await page.evaluate(() => sessionStorage.getItem("om.invitation"))).toBeNull();
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });

  test("says when the link has no token", async ({ page }) => {
    await page.goto("/invitations/accept");
    await expect(page.getByRole("main").getByRole("alert")).toHaveText(t("invitation.unknown"));
  });
});
