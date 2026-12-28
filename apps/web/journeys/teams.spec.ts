import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, emailTo, expectAccessible, journeyEmail, signUp } from "./support";

// A team, and the organization switcher, end to end: an owner invites someone who has no account yet; they sign up
// with the invited address, follow the link from the email and join; the owner changes their role and removes them.
// Along the way the invited person switches between their own organization and the owner's, and the owner creates
// another organization. Every step reads the backend's state after a reload.

const DOMAIN = "team-shop.localhost";
const OWNER = "Ada Tester";
const MEMBER = "Grace Tester";

/** The organization switcher in the top bar (the journeys run at desktop width). */
function switcher(page: Page) {
  return page.getByRole("button", { name: new RegExp(`^${t("organizations.select")}:`) });
}

/** Opens the switcher, clicking until the page has hydrated and the menu opens. */
async function openSwitcher(page: Page, item: RegExp | string) {
  await expect(async () => {
    await switcher(page).click();
    await expect(page.getByRole("menuitemradio", { name: item }).or(page.getByRole("menuitem", { name: item }))).toBeVisible({
      timeout: 2_000,
    });
  }).toPass();
}

test("invites a member, who joins; changes their role, removes them, and switches organizations", async ({ page, browser, baseURL }) => {
  // The owner signs up and adds a website.
  await signUp(page, { firstName: "Ada" });
  await addWebsite(page, DOMAIN);

  // The owner invites an address that has no account yet, as a viewer.
  const invitedEmail = journeyEmail();
  await page.goto("/settings?tab=team");
  await expectAccessible(page, t("settingsPage.title"));
  const form = page.getByRole("form", { name: t("team.inviteLabel") });
  await expect(async () => {
    await form.getByLabel(t("team.email")).fill(invitedEmail);
    await form.getByLabel(t("team.role")).selectOption("viewer");
    await form.getByRole("button", { name: t("team.invite") }).click();
    await expect(form.getByText(t("team.invited"))).toBeVisible({ timeout: 2_000 });
  }).toPass();
  const invitations = page.getByRole("list", { name: t("team.invitationsLabel") });
  await expect(invitations).toContainText(invitedEmail);

  // The invitation email links to the web app with the token in the fragment.
  const email = await emailTo(invitedEmail);
  const link = email.Text.match(/https?:\/\/\S+\/invitations\/accept#token=[A-Za-z0-9_-]+/)?.[0];
  expect(link, "the invitation link in the email").toBeTruthy();
  expect(link!.startsWith(`${baseURL}/`), "the link points at the web app").toBe(true);

  // The invited person signs up with that address in their own browser, then follows the link.
  const memberContext = await browser.newContext({ baseURL });
  const member = await memberContext.newPage();
  await signUp(member, { email: invitedEmail, firstName: "Grace" });
  await member.goto(link!);
  await expect(member.getByRole("heading", { level: 1, name: t("invitation.title") })).toBeVisible();
  await expect(
    member.getByText(t("invitation.offerBy", { name: OWNER, organization: OWNER, role: t("team.role.viewer") })),
  ).toBeVisible();
  await expectAccessible(member, t("invitation.title"));
  await member.getByRole("button", { name: t("invitation.join", { organization: OWNER }) }).click();
  await expect(member.getByRole("main").getByRole("status")).toHaveText(
    t("invitation.joined", { organization: OWNER, role: t("team.role.viewer") }),
  );

  // They are in two organizations now. They switch to their own, which is kept after a reload, then to the
  // owner's, where they see its website.
  await member.goto("/");
  await openSwitcher(member, new RegExp(OWNER));
  await expect(member.getByRole("menuitemradio", { name: new RegExp(MEMBER) })).toBeVisible();
  await expectAccessible(member, "");
  await member.getByRole("menuitemradio", { name: new RegExp(MEMBER) }).click();
  await expect(switcher(member)).toHaveAccessibleName(new RegExp(`${MEMBER}$`));
  await member.reload();
  await expect(switcher(member)).toHaveAccessibleName(new RegExp(`${MEMBER}$`));
  await openSwitcher(member, new RegExp(OWNER));
  await member.getByRole("menuitemradio", { name: new RegExp(OWNER) }).click();
  await expect(switcher(member)).toHaveAccessibleName(new RegExp(`${OWNER}$`));
  await member.reload();
  await expect(switcher(member)).toHaveAccessibleName(new RegExp(`${OWNER}$`));
  await expect(member.getByRole("button", { name: `${t("topbar.selectSite")}: ${DOMAIN}` })).toBeVisible();

  // The owner sees the new member, no longer the invitation, and makes them an editor.
  await page.reload();
  const role = page.getByRole("combobox", { name: t("team.roleOf", { name: MEMBER }) });
  await expect(role).toHaveValue("viewer");
  await expect(invitations).toHaveCount(0);
  await role.selectOption("editor");
  await page.reload();
  await expect(role).toHaveValue("editor");
  await expectAccessible(page, t("settingsPage.title"));

  // The member sees their new role in the owner's team.
  await member.goto("/settings?tab=team");
  await expect(member.getByRole("list", { name: t("team.membersLabel") })).toContainText(
    `${MEMBER}${t("team.you")}`,
  );
  await expect(member.getByText(t("team.readOnly"))).toBeVisible();

  // The owner removes them, after confirming.
  await page.getByRole("button", { name: `${t("team.remove")} ${MEMBER}` }).click();
  const confirm = page.getByRole("group", { name: t("team.confirmRemove", { name: MEMBER }) });
  await expectAccessible(page, t("settingsPage.title"));
  await confirm.getByRole("button", { name: t("team.remove") }).click();
  await expect(confirm).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole("combobox", { name: t("team.roleOf", { name: MEMBER }) })).toHaveCount(0);

  // The removed member is back in their own organization, and the owner's is no longer offered.
  await member.goto("/");
  await expect(switcher(member)).toHaveAccessibleName(new RegExp(`${MEMBER}$`));
  await openSwitcher(member, t("organizations.create"));
  await expect(member.getByRole("menuitemradio", { name: new RegExp(OWNER) })).toHaveCount(0);
  await memberContext.close();

  // The owner creates another organization and is switched to it; their first one is still offered.
  await page.goto("/");
  await openSwitcher(page, t("organizations.create"));
  await page.getByRole("menuitem", { name: t("organizations.create") }).click();
  const dialog = page.getByRole("dialog", { name: t("organizations.createTitle") });
  await dialog.getByLabel(t("organizations.name")).fill("Client Ltd");
  await expectAccessible(page, "");
  await dialog.getByRole("button", { name: t("organizations.createButton") }).click();
  await expect(dialog).toHaveCount(0);
  await page.reload();
  await expect(switcher(page)).toHaveAccessibleName(/Client Ltd$/);
  await openSwitcher(page, new RegExp(OWNER));
  await page.getByRole("menuitemradio", { name: new RegExp(OWNER) }).click();
  await expect(switcher(page)).toHaveAccessibleName(new RegExp(`${OWNER}$`));
});
