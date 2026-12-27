import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Reports → Email reports and the pages behind the links in report emails, against the mock API (API_MOCKING=enabled),
// which answers with the contract's examples: two schedules, and the subscription of partner@example.org for every
// link. The backend's integration tests cover the sending, the confirmation and the unsubscribing.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
const TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE";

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

test.describe("Reports → Email reports", () => {
  test("opens from the link, lists the schedules with each recipient's status, without serious axe violations", async ({
    page,
  }) => {
    await page.goto("/reports?tab=email");
    await expect(page.getByRole("tab", { name: t("reportsPage.tabEmail") })).toHaveAttribute("aria-selected", "true");
    const list = page.getByRole("list", { name: t("reportSchedules.listLabel") });
    await expect(list.getByRole("paragraph").getByText("Overview, Weekly", { exact: true })).toBeVisible();
    await expect(list.getByRole("paragraph").getByText("Visitors by country, Monthly", { exact: true })).toBeVisible();
    const recipients = list.getByRole("list", { name: "Recipients of Overview, Weekly" });
    await expect(recipients.getByRole("listitem")).toHaveText([
      `ana@example.com${t("reportSchedules.statusActive")}`,
      `partner@example.org${t("reportSchedules.statusPending")}`,
    ]);
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });

  test("schedules a custom report", async ({ page }) => {
    await page.goto("/reports?tab=email");
    const form = page.getByRole("form", { name: t("reportSchedules.formLabel") });
    await form.getByLabel(t("reportSchedules.report")).selectOption({ label: "Visitors by country" });
    await form.getByLabel(t("reportSchedules.frequency")).selectOption({ label: t("reportSchedules.monthly") });
    await form.getByLabel(t("reportSchedules.recipients")).fill("ana@example.com\npartner@example.org");
    // A click before the page has hydrated submits nothing, so press again until the form answers.
    await expect(async () => {
      await form.getByRole("button", { name: t("reportSchedules.create") }).click();
      await expect(form.getByRole("status")).toHaveText(t("reportSchedules.created"), { timeout: 2_000 });
    }).toPass();
  });

  test("opens the custom report that a report email links to", async ({ page }) => {
    await page.goto("/reports?tab=custom&report=0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b");
    await expect(page.getByRole("tab", { name: t("reportsPage.tabCustom") })).toHaveAttribute("aria-selected", "true");
    await expect(page.getByRole("textbox", { name: t("customReports.field.name") })).toHaveValue("Visitors by country");
  });
});

test.describe("the links in report emails", () => {
  // Signed out: the links work for anyone, members or not.
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);
  });

  test("confirms an address after the button is pressed, without serious axe violations", async ({ page }) => {
    await page.goto(`/emails/confirm#token=${TOKEN}`);
    await expect(page).toHaveURL(/\/emails\/confirm$/);
    await expect(page.getByRole("heading", { name: t("reportEmails.confirmTitle") })).toBeVisible();
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
    await page.getByRole("button", { name: t("reportEmails.confirmButton") }).click();
    await expect(page.getByRole("status")).toHaveText(
      "partner@example.org now gets the weekly Overview report of example.com.",
    );
  });

  test("unsubscribes", async ({ page }) => {
    await page.goto(`/emails/unsubscribe#token=${TOKEN}`);
    await page.getByRole("button", { name: t("reportEmails.unsubscribeButton") }).click();
    await expect(page.getByRole("status")).toHaveText(
      "partner@example.org no longer gets the weekly Overview report of example.com.",
    );
  });

  test("says a link without a token is unknown", async ({ page }) => {
    await page.goto("/emails/unsubscribe");
    await expect(page.getByRole("main").getByRole("alert")).toHaveText(t("reportEmails.unknownLink"));
  });
});
