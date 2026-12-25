import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, expectAccessible, signUp } from "./support";

// A new user's first visit: sign up, add a website, install the snippet on it, send an event and see it on the
// dashboard and in the Event Explorer, where the next event arrives live. The website is a page served by the test on a loopback address under shop.localhost, so Chrome lets it
// load the tracking script from the web app and send to the backend (both on localhost), as on a real website.

const SHOP = "shop.localhost";

let shop: Server;
let snippet = "";

test.beforeAll(async () => {
  shop = createServer((_request, response) => {
    response.setHeader("Content-Type", "text/html; charset=utf-8");
    response.end(`<!doctype html><html lang="en"><head><title>Shop</title>${snippet}</head><body><h1>Shop</h1></body></html>`);
  });
  await new Promise<void>((resolve) => shop.listen(0, "127.0.0.1", resolve));
});

test.afterAll(async () => {
  await new Promise((resolve) => shop.close(resolve));
});

test("signs up, adds a website, receives its first event and shows it on the dashboard", async ({ page, context }) => {
  await signUp(page);
  await expectAccessible(page, t("onboarding.title"));

  const site = await addWebsite(page, SHOP);
  snippet = (await page.getByLabel(`${t("devPage.snippetLabel")}: HTML`).innerText()).trim();
  expect(snippet).toContain('data-key="om_pk_');
  await expect(page.getByText(t("onboarding.waiting"))).toBeVisible();
  await expectAccessible(page, t("onboarding.title"));

  // A visitor opens a page of the website, which has the snippet in its <head>.
  const visitor = await context.newPage();
  const sent = visitor.waitForResponse((response) => response.url().includes("/t/v1/") && response.request().method() === "POST");
  await visitor.goto(`http://${SHOP}:${(shop.address() as AddressInfo).port}/products?utm_source=journey`);
  expect((await sent).status()).toBe(202);
  await visitor.close();

  // The installation check repeats every few seconds until the event is stored.
  // The installation check's status; the snippet's copy button has its own.
  const status = page.getByRole("status").filter({ hasText: /First event received on/ });
  await expect(status).toBeVisible({ timeout: 60_000 });
  await status.getByRole("link", { name: t("onboarding.toDashboard") }).click();
  await expect(page).toHaveURL(new RegExp(`/\\?site=${site}$`));

  // The stat cards of the default range, which includes today in the website's timezone.
  for (const label of [t("stats.visitors"), t("stats.pageviews")]) {
    const card = page.locator('[data-slot="card"]').filter({ has: page.getByRole("heading", { name: label, exact: true }) });
    await expect(card.locator("p").first(), label).toHaveText("1");
  }
  await expectAccessible(page, t("app.name"));

  // The Event Explorer lists the stored pageview with its enrichment, then streams the next one as it arrives.
  await page.goto(`/explorer?site=${site}`);
  const rows = page.getByRole("table").locator("tbody tr");
  await expect(rows).toHaveCount(1);
  await expect(rows.first()).toContainText("/products");
  await page.getByRole("tab", { name: t("explorerPage.enrichment") }).click();
  await expect(page.getByRole("tabpanel", { name: t("explorerPage.enrichment") })).toContainText("source=journey");
  await expect(page.getByRole("status").filter({ hasText: t("explorerPage.status.live") })).toBeVisible({ timeout: 30_000 });

  const next = await context.newPage();
  const sentNext = next.waitForResponse((response) => response.url().includes("/t/v1/") && response.request().method() === "POST");
  await next.goto(`http://${SHOP}:${(shop.address() as AddressInfo).port}/checkout`);
  expect((await sentNext).status()).toBe(202);
  await next.close();
  await expect(rows).toHaveCount(2, { timeout: 30_000 });
  await expect(rows.first()).toContainText("/checkout");
  await expectAccessible(page, t("explorerPage.title"));

  await page.getByRole("tab", { name: t("explorerPage.tabRejected") }).click();
  await expect(page.getByText(t("explorerPage.noRejected.title"))).toBeVisible();
});
