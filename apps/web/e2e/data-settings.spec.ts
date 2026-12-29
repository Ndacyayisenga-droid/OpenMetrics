import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Settings → Data against the mock API (API_MOCKING=enabled). The mock answers reads and writes with the contract's
// examples, so a write is answered but not stored; the backend's integration tests cover that. Uploads go to the
// examples' object storage (https://storage.example.com, allowed by OBJECT_STORAGE_URL in playwright.config.ts),
// which each test answers itself.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page, scope = "main"): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include(scope).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.beforeEach(async ({ page }) => {
  await page.goto("/settings?tab=data");
  await expect(page.getByRole("tab", { name: t("settingsPage.tabData"), selected: true })).toBeVisible();
});

test("shows the website's exports, schedules, imports and deletions without serious axe violations", async ({ page }) => {
  await expect(page.getByText(t("dataSettings.site", { name: "Open Metrics" }))).toBeVisible();
  await expect(page.getByRole("form", { name: t("dataExports.formLabel") })).toBeVisible();
  // The contract's examples: a succeeded export, a failed import with row errors, a completed deletion.
  await expect(page.getByRole("link", { name: new RegExp(t("dataExports.download")) })).toHaveAttribute(
    "href",
    /^https:\/\/storage\.example\.com\//,
  );
  const imports = page.getByRole("list", { name: t("dataImports.listLabel") });
  await expect(imports.getByText("2 rows are invalid. Nothing was imported.")).toBeVisible();
  await imports.getByText(t("dataImports.rowErrors", { count: 2 })).click();
  await expect(imports.getByText("Required.")).toBeVisible();
  await expect(page.getByRole("list", { name: t("dataDeletions.listLabel") }).getByText(t("dataStatus.completed"))).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
});

test("links to the guarantees for deleted data and exported files", async ({ page }) => {
  await expect(page.getByRole("link", { name: t("dataDeletions.docs"), exact: false })).toHaveAttribute("href", "https://docs.open-metrics.com/data/guarantees/#deletion");
  const exports = page.getByRole("link", { name: t("dataExports.docs"), exact: false });
  await expect(exports).toHaveAttribute("href", "https://docs.open-metrics.com/data/guarantees/#kept");
  await expect(exports).toHaveAttribute("target", "_blank");
});

test("queues an export and adds a schedule", async ({ page }) => {
  const exportForm = page.getByRole("form", { name: t("dataExports.formLabel") });
  await exportForm.getByLabel(t("dataExports.format")).selectOption("parquet");
  await exportForm.getByRole("button", { name: t("dataExports.create") }).click();
  await expect(exportForm.getByRole("status")).toHaveText(t("dataExports.queued"));

  const scheduleForm = page.getByRole("form", { name: t("dataSchedules.formLabel") });
  await scheduleForm.getByLabel(t("dataSchedules.frequency")).selectOption("monthly");
  await scheduleForm.getByRole("button", { name: t("dataSchedules.create") }).click();
  await expect(scheduleForm.getByRole("status")).toHaveText(t("dataSchedules.created"));
});

test("previews a CSV file, uploads it to the storage with its exact size, and starts the import", async ({ page }) => {
  const csv = "timestamp,name,visitor_id,url\n2026-12-01T10:00:00Z,pageview,v1,https://example.com/\n";
  const uploads: { method: string; body: string }[] = [];
  await page.route("https://storage.example.com/**", async (route) => {
    const request = route.request();
    uploads.push({ method: request.method(), body: request.postData() ?? "" });
    await route.fulfill({ status: 200, headers: { "Access-Control-Allow-Origin": "*" } });
  });
  const form = page.getByRole("form", { name: t("dataImports.formLabel") });

  await form.getByLabel(t("dataImports.file"), { exact: true }).setInputFiles({ name: "history.csv", mimeType: "text/csv", buffer: Buffer.from(csv) });

  const preview = form.getByRole("region", { name: /Preview of history\.csv/ });
  await expect(preview.getByRole("columnheader", { name: /visitor_id/ })).toContainText(t("dataImports.columnRequired"));
  await expect(preview.getByRole("cell", { name: "https://example.com/" })).toBeVisible();
  expect(await blockingViolations(page, "form[aria-label='New import']"), "serious or critical axe violations").toEqual([]);

  await form.getByRole("button", { name: t("dataImports.create") }).click();
  await expect(form.getByRole("status")).toHaveText(t("dataImports.started"));
  expect(uploads).toEqual([{ method: "PUT", body: csv }]);
});

test("names the columns a CSV file lacks and does not upload it", async ({ page }) => {
  const form = page.getByRole("form", { name: t("dataImports.formLabel") });
  await form.getByLabel(t("dataImports.file"), { exact: true }).setInputFiles({
    name: "bad.csv",
    mimeType: "text/csv",
    buffer: Buffer.from("timestamp,event\n2026-12-01T10:00:00Z,pageview\n"),
  });
  await expect(form.getByText(t("dataImports.previewUnknownColumns", { columns: "event" }))).toBeVisible();
  await expect(form.getByText(t("dataImports.previewMissingColumns", { columns: "name, visitor_id" }))).toBeVisible();
  await expect(form.getByRole("button", { name: t("dataImports.create") })).toBeDisabled();
});

test("asks before deleting data, with a summary of the scope, then requests the deletion", async ({ page }) => {
  const form = page.getByRole("form", { name: t("dataDeletions.formLabel") });
  await form.getByLabel(t("dataSettings.environment")).selectOption("production");
  await form.getByLabel(t("dataDeletions.eventName")).fill("signup");
  const summary = t("dataDeletions.summary", {
    criteria: [
      t("dataDeletions.summaryEnvironment", { environment: "production" }),
      t("dataDeletions.summaryEvent", { name: "signup" }),
    ].join(", "),
  });
  await expect(form.getByText(summary)).toBeVisible();
  await form.getByRole("button", { name: t("dataDeletions.create") }).click();

  const dialog = page.getByRole("dialog", { name: t("dataDeletions.confirmTitle") });
  await expect(dialog.getByText(summary)).toBeVisible();
  expect(await blockingViolations(page, '[role="dialog"]'), "serious or critical axe violations in the dialog").toEqual([]);
  await dialog.getByRole("button", { name: t("dataDeletions.confirm") }).click();
  await expect(dialog).toBeHidden();
  await expect(form.getByRole("status")).toHaveText(t("dataDeletions.requested"));
});

test("works with the keyboard: the deletion dialog opens, traps focus and closes with Escape", async ({ page }) => {
  const form = page.getByRole("form", { name: t("dataDeletions.formLabel") });
  await form.getByLabel(t("dataDeletions.eventName")).fill("signup");
  await form.getByRole("button", { name: t("dataDeletions.create") }).focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: t("dataDeletions.confirmTitle") });
  await expect(dialog).toBeVisible();
  await expect(dialog.locator(":focus")).toHaveCount(1);
  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(form.getByRole("status")).toHaveText("");
});
