import { randomBytes } from "node:crypto";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, expectAccessible, signUp } from "./support";

// Sharing a dashboard: an owner creates a password-protected link with some views, someone without an account opens
// it, enters the password and sees only those views, and after the owner revokes it the link no longer works.

const DOMAIN = "board.localhost";

test("shares a dashboard, opens it signed out with its password, and revokes it", async ({ page, browser }) => {
  await signUp(page);
  const site = await addWebsite(page, DOMAIN);
  const password = `share-${randomBytes(6).toString("hex")}`;

  await page.goto(`/settings?tab=sharing&site=${site}`);
  await expect(page.getByRole("tab", { name: t("settingsPage.tabSharing"), selected: true })).toBeVisible();
  const form = page.getByRole("form", { name: t("sharing.formLabel") });
  await form.getByLabel(t("sharing.name")).fill("Board");
  await form.getByLabel(t("sharing.password")).fill(password);
  await form.getByRole("checkbox", { name: new RegExp(`^${t("sharing.section.sources")}`) }).uncheck();
  await form.getByRole("checkbox", { name: new RegExp(`^${t("sharing.section.devices")}`) }).check();
  await form.getByRole("button", { name: t("sharing.create") }).click();
  const created = form.getByLabel(t("sharing.newLink"));
  await expect(created).toHaveText(/\/share\/[A-Za-z0-9_-]{43}$/);
  const link = (await created.innerText()).trim();
  const list = page.getByRole("list", { name: t("sharing.listLabel") });
  await expect(list.getByRole("listitem")).toHaveCount(1);
  await expect(list.getByRole("listitem").first()).toContainText(`Board${t("sharing.withPassword")}`);
  await expectAccessible(page, t("settingsPage.title"));

  // Someone without an account, in a browser of their own.
  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(link);
  await expect(visitor.getByRole("heading", { level: 1, name: DOMAIN })).toBeVisible();
  await expectAccessible(visitor, t("share.pageTitle"));
  await visitor.getByLabel(t("share.password")).fill("not the password");
  await visitor.getByRole("button", { name: t("share.open") }).click();
  await expect(visitor.getByRole("main").getByRole("alert")).toHaveText(t("share.passwordWrong"));
  await visitor.getByLabel(t("share.password")).fill(password);
  await visitor.getByRole("button", { name: t("share.open") }).click();

  await expect(visitor.getByRole("region", { name: t("share.totals") })).toBeVisible();
  await expect(visitor.getByRole("navigation", { name: t("share.ranges") })).toBeVisible();
  await expect(visitor.getByRole("heading", { name: t("acquisition.sources") })).toHaveCount(0);
  await expect(visitor.getByRole("link", { name: t("nav.settings") })).toHaveCount(0);
  await expectAccessible(visitor, t("share.pageTitle"));
  // The password is remembered for this link: another range opens without asking again.
  await visitor.getByRole("link", { name: t("topbar.range.7d") }).click();
  await expect(visitor).toHaveURL(/\?range=7d$/);
  await expect(visitor.getByRole("region", { name: t("share.totals") })).toBeVisible();

  // The owner revokes the link; it stops working at once, even with the remembered password.
  await list.getByRole("button", { name: `${t("sharing.revoke")} Board` }).click();
  await page.getByRole("group", { name: t("sharing.confirmRevoke", { name: "Board" }) }).getByRole("button", { name: t("sharing.revoke") }).click();
  await expect(page.getByText(t("sharing.empty"))).toBeVisible();

  await visitor.reload();
  await expect(visitor.getByRole("heading", { level: 1, name: t("share.goneTitle") })).toBeVisible();
  await expectAccessible(visitor, t("share.pageTitle"));
  await visitor.context().close();
});
