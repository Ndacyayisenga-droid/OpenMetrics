import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, expectAccessible, panel, signUp } from "./support";

// Looking after a website: rotate its tracking key, change its timezone and remove it. Every change is checked
// again after a reload, so it was stored by the backend and not only shown by the page.

const DOMAIN = "blog.localhost";

test("rotates the tracking key, changes the timezone and removes the website", async ({ page }) => {
  await signUp(page);
  const site = await addWebsite(page, DOMAIN);

  await page.goto(`/websites/${site}/settings?site=${site}`);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("siteSettings.title", { name: DOMAIN }));
  await expectAccessible(page, t("siteSettings.metaTitle"));

  // Rotate the key, keeping the old one working for 24 hours.
  const keyCard = panel(page, t("siteSettings.trackingKey"));
  const key = keyCard.locator("code");
  const oldKey = (await key.innerText()).trim();
  expect(oldKey).toMatch(/^om_pk_/);
  await keyCard.getByRole("button", { name: t("siteSettings.rotate") }).click();
  const rotate = page.getByRole("dialog", { name: t("siteSettings.rotateTitle") });
  await expect(rotate.getByRole("radio", { name: new RegExp(t("siteSettings.rotateGrace")) })).toBeChecked();
  await expectAccessible(page, t("siteSettings.metaTitle"));
  await rotate.getByRole("button", { name: t("siteSettings.rotateConfirm") }).click();
  await expect(rotate).toBeHidden();
  await expect(key).not.toHaveText(oldKey);
  const newKey = (await key.innerText()).trim();
  expect(newKey).toMatch(/^om_pk_/);
  await expect(keyCard).toContainText(oldKey);

  // Change the timezone.
  const timezone = page.getByLabel(t("websitesPage.timezoneLabel"));
  await timezone.selectOption("Pacific/Auckland");
  await expect(page.getByText(t("siteSettings.timezoneWarning"))).toBeVisible();
  await page.getByRole("button", { name: t("siteSettings.save") }).click();
  await expect(page.getByText(t("siteSettings.saved"))).toBeVisible();

  await page.reload();
  await expect(key).toHaveText(newKey);
  await expect(keyCard).toContainText(oldKey);
  await expect(timezone).toHaveValue("Pacific/Auckland");

  // Remove the website.
  const danger = panel(page, t("siteSettings.danger"));
  await danger.getByRole("button", { name: t("websitesPage.remove") }).click();
  const remove = page.getByRole("dialog", { name: t("websitesPage.removeTitle", { domain: DOMAIN }) });
  await expectAccessible(page, t("siteSettings.metaTitle"));
  await remove.getByRole("button", { name: t("websitesPage.removeConfirm") }).click();

  await expect(page).toHaveURL(/\/websites(\?|$)/);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
  await page.reload();
  // The list has loaded and is empty: the user's only website is gone.
  await expect(page.getByRole("heading", { name: t("empty.noWebsites.title") })).toBeVisible();
  await expect(page.getByRole("main").getByText(DOMAIN)).toHaveCount(0);
  await expectAccessible(page, t("websitesPage.title"));
});
