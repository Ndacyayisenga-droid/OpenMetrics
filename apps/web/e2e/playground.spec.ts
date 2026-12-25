import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The playground and the Explorer's test event against the mock tracking endpoint (src/mocks/tracking.ts), which
// answers with the backend's reason codes for the request and event checks it mirrors.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

test("sends events through ingest and shows the reason code of every rejected one", async ({ page, isMobile }) => {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  await page.getByRole("navigation", { name: "Primary" }).getByRole("link", { name: t("nav.playground") }).click();
  await expect(page.getByRole("heading", { name: t("playground.title"), level: 1 })).toBeVisible();
  await expect(page.getByText(/^Sends to production: accepted events count/)).toBeVisible();

  // The template is accepted.
  await page.getByRole("button", { name: t("playground.send"), exact: true }).click();
  await expect(page.getByText("HTTP 202")).toBeVisible();
  await expect(page.getByText(t("playground.summary", { accepted: 1, rejected: 0, warnings: 0 }))).toBeVisible();
  await expect(page.getByRole("link", { name: t("playground.openExplorer") })).toBeVisible();

  // An invalid name is rejected with the API's reason code, and so is the request when no event is left.
  const body = page.getByRole("textbox", { name: t("playground.body") });
  await body.fill(JSON.stringify({ events: [{ event_id: ID, name: "sign up" }, { event_id: ID, name: "signup" }] }, null, 2));
  await page.getByRole("button", { name: t("playground.send"), exact: true }).click();
  await expect(page.getByText(t("playground.summary", { accepted: 1, rejected: 1, warnings: 0 }))).toBeVisible();
  const rejected = page.getByRole("table", { name: t("playground.rejected") });
  await expect(rejected.getByRole("cell", { name: "invalid_event_name" })).toBeVisible();
  await expect(rejected.getByRole("cell", { name: "/events/0/name" })).toBeVisible();

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await body.fill(JSON.stringify({ events: [{ event_id: ID, name: "pageview" }] }));
  await page.getByRole("button", { name: t("playground.send"), exact: true }).click();
  await expect(page.getByText("HTTP 422")).toBeVisible();
  await expect(page.getByText("events_rejected")).toBeVisible();
  await expect(page.getByRole("cell", { name: "/events/0/url" })).toBeVisible();

  await body.fill('{"events": [');
  await page.getByRole("button", { name: t("playground.send"), exact: true }).click();
  await expect(page.getByText("HTTP 400")).toBeVisible();
  await expect(page.getByText("invalid_json")).toBeVisible();
  await expect(page.getByText(t("playground.noCode"))).toBeVisible();
});

test("shows the code that sends the same events", async ({ page }) => {
  await page.goto("/playground?environment=staging");
  await expect(page.getByText(t("playground.sendsTo", { environment: "staging" }))).toBeVisible();
  await page.getByRole("button", { name: t("playground.template.purchase") }).click();

  await expect(page.getByLabel(`${t("playground.code")}: JavaScript`)).toContainText('window.openmetrics.track("purchase"');
  await page.getByRole("tab", { name: "cURL" }).click();
  await expect(page.getByLabel(`${t("playground.code")}: cURL`)).toContainText("/t/v1/events?key=om_pk_K2wP8sQd4Lm7Xr9Tb3Vn6Hc5Jy1Fg0Za");
  await page.getByRole("tab", { name: "Node.js" }).click();
  await expect(page.getByLabel(`${t("playground.code")}: Node.js`)).toContainText('"X-OM-Key": "om_pk_K2wP8sQd4Lm7Xr9Tb3Vn6Hc5Jy1Fg0Za"');
});

test("sends a test event from the Event Explorer", async ({ page }) => {
  await page.goto("/explorer");
  await page.getByRole("button", { name: t("explorerPage.sendTestEvent") }).click();
  await expect(page.getByRole("status").filter({ hasText: "test_event" })).toHaveText(
    t("explorerPage.testEventAccepted", { name: "test_event" }),
  );
});
