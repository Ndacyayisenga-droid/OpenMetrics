import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The notification centre in the top bar and Settings → Notifications, against the mock API (API_MOCKING=enabled).
// The mock answers with the contract's examples: an unread usage warning and a read traffic alert; the default
// channels with traffic alerts in the app only; and the site's traffic-drop and "Signup" goal alerts. The mock's user
// owns the organization, so they may add and delete alerts.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page, include = "body"): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include(include).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test("opens the notification centre and goes to a notification's cause, without serious axe violations", async ({ page }) => {
  await page.goto("/");
  const bell = page.getByRole("button", { name: t("notifications.openUnread", { count: "1" }) });
  // Clicked until the page has hydrated and the centre opens.
  await expect(async () => {
    await bell.click();
    await expect(page.getByRole("list", { name: t("notifications.title") })).toBeVisible({ timeout: 2_000 });
  }).toPass();
  const list = page.getByRole("list", { name: t("notifications.title") });
  await expect(list.getByRole("button")).toHaveCount(2);
  await expect(list.getByText("Acme: 80% of the production event allowance used")).toBeVisible();
  expect(await blockingViolations(page, "[data-slot=popover-content]"), "serious or critical axe violations").toEqual([]);

  await list.getByRole("button", { name: /80% of the production event allowance used/ }).click();
  await expect(page).toHaveURL(/\/billing$/);
});

test("changes a channel and adds and deletes an alert on Settings → Notifications, without serious axe violations", async ({ page }) => {
  await page.goto("/settings?tab=notifications");
  const email = page.getByRole("switch", { name: t("notifications.emailFor", { kind: t("notifications.kind.alert_traffic") }) });
  await expect(email).not.toBeChecked();
  await expect(
    page.getByRole("switch", { name: t("notifications.emailFor", { kind: t("notifications.kind.usage_hard") }) }),
  ).toHaveAttribute("aria-disabled", "true");
  await expect(page.getByText(t("sample.badge"))).toHaveCount(0);
  const rules = page.getByRole("list", { name: /^Alerts of / });
  await expect(rules.getByRole("listitem")).toHaveCount(2);
  await expect(rules.getByText("Signup: fewer than 5 conversions in a day")).toBeVisible();
  expect(await blockingViolations(page, "main"), "serious or critical axe violations").toEqual([]);

  // Saved at once; the mock answers with the contract's example, so the switch shows what the server stored.
  await expect(async () => {
    await email.click();
    await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0, { timeout: 2_000 });
    await expect(page.getByRole("main").getByRole("switch", { name: /^Email: Traffic alerts/ })).toBeEnabled();
  }).toPass();

  await page.getByRole("button", { name: t("alerts.add") }).click();
  await expect(page.getByRole("status").filter({ hasText: /^Added:/ })).toBeVisible();
  await expect(rules.getByRole("listitem")).toHaveCount(3);

  await page.getByRole("button", { name: /Delete the alert: Signup/ }).click();
  await expect(rules.getByRole("listitem")).toHaveCount(2);
  await expect(rules.getByText("Signup: fewer than 5 conversions in a day")).toHaveCount(0);
});
