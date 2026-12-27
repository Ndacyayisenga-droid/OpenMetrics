import { expect, test } from "@playwright/test";
import { formatLongDate, t } from "../src/lib/messages";
import { addWebsite, expectAccessible, signUp, statValue } from "./support";

// Managing a website's data, as an owner: import history from a CSV file, export it again and compare it with what
// was sent, delete some events and see the deletion complete, then lower the retention period and see the older data
// disappear. tools/journeys.mjs runs the deletion and retention jobs every few seconds instead of daily.

const DOMAIN = "history.localhost";
const DAY = 86_400_000;

/** A UTC date `days` before today, as YYYY-MM-DD. */
const daysAgo = (days: number) => new Date(Date.now() - days * DAY).toISOString().slice(0, 10);

const OLD = daysAgo(60);
const RECENT = daysAgo(1);
const ROWS = [
  { timestamp: `${OLD}T12:00:00Z`, name: "pageview", visitor_id: "old-1", url: `https://${DOMAIN}/archive` },
  { timestamp: `${OLD}T12:01:00Z`, name: "pageview", visitor_id: "old-2", url: `https://${DOMAIN}/archive` },
  { timestamp: `${OLD}T12:02:00Z`, name: "pageview", visitor_id: "old-3", url: `https://${DOMAIN}/` },
  { timestamp: `${RECENT}T12:00:00Z`, name: "pageview", visitor_id: "new-1", url: `https://${DOMAIN}/pricing` },
  { timestamp: `${RECENT}T12:01:00Z`, name: "pageview", visitor_id: "new-2", url: `https://${DOMAIN}/` },
  { timestamp: `${RECENT}T12:02:00Z`, name: "signup", visitor_id: "new-2", url: `https://${DOMAIN}/signup` },
];
const CSV = ["timestamp,name,visitor_id,url", ...ROWS.map((row) => [row.timestamp, row.name, row.visitor_id, row.url].join(","))].join("\n") + "\n";

/** Parses the export's CSV (a header row; values without line breaks, quoted when they hold commas or quotes). */
function parseCsv(text: string): Record<string, string>[] {
  const split = (line: string) =>
    [...line.matchAll(/("(?:[^"]|"")*"|[^,]*)(,|$)/g)].slice(0, -1).map(([, value]) =>
      value.startsWith('"') ? value.slice(1, -1).replaceAll('""', '"') : value,
    );
  const [header, ...lines] = text.trim().split("\n");
  const columns = split(header);
  return lines.map((line) => Object.fromEntries(split(line).map((value, i) => [columns[i], value])));
}

test.use({ timezoneId: "UTC" });

test("imports history, exports it, deletes events and lowers the retention period", async ({ page }) => {
  test.setTimeout(420_000);
  await signUp(page);
  const site = await addWebsite(page, DOMAIN);

  await test.step("import a CSV file with events from 60 days ago and yesterday", async () => {
    await page.goto(`/settings?tab=data&site=${site}`);
    await expect(page.getByRole("tab", { name: t("settingsPage.tabData"), selected: true })).toBeVisible();
    await expectAccessible(page, t("settingsPage.title"));
    const form = page.getByRole("form", { name: t("dataImports.formLabel") });
    await form.getByLabel(t("dataImports.file"), { exact: true }).setInputFiles({ name: "history.csv", mimeType: "text/csv", buffer: Buffer.from(CSV) });
    await expect(form.getByRole("region", { name: /Preview of history\.csv/ })).toBeVisible();
    await form.getByRole("button", { name: t("dataImports.create") }).click();
    await expect(form.getByRole("status")).toHaveText(t("dataImports.started"));
    const imports = page.getByRole("list", { name: t("dataImports.listLabel") });
    await expect(imports.getByText(t("dataImports.importedRange", { rows: "6", from: formatLongDate(OLD), to: formatLongDate(RECENT) }))).toBeVisible({ timeout: 90_000 });
  });

  await test.step("see the imported days on the dashboard", async () => {
    await page.goto(`/?site=${site}&range=90d`);
    // Visitors are counted per day: three 60 days ago, two yesterday.
    await expect(async () => {
      await page.reload();
      await expect(statValue(page, t("stats.visitors"))).toHaveText("5", { timeout: 2_000 });
    }).toPass({ timeout: 60_000 });
    await expect(statValue(page, t("stats.pageviews"))).toHaveText("5");
    await expect(statValue(page, t("stats.customEvents"))).toHaveText("1");
  });

  await test.step("export the raw events and compare them with the file", async () => {
    await page.goto(`/settings?tab=data&site=${site}`);
    const form = page.getByRole("form", { name: t("dataExports.formLabel") });
    // A date typed before the page has hydrated is lost, and the export would cover the default 30 days.
    await page.waitForFunction(() => {
      const input = document.getElementById("export-from");
      return input !== null && Object.keys(input).some((key) => key.startsWith("__reactProps"));
    });
    await form.getByLabel(t("dataSettings.from")).fill(daysAgo(70));
    await form.getByLabel(t("dataSettings.to")).fill(daysAgo(0));
    await form.getByRole("button", { name: t("dataExports.create") }).click();
    await expect(form.getByRole("status")).toHaveText(t("dataExports.queued"));
    await expect(page.getByText(t("dataSettings.dateRange", { from: formatLongDate(daysAgo(70)), to: formatLongDate(daysAgo(0)) }))).toBeVisible();
    const download = page.getByRole("link", { name: new RegExp(t("dataExports.download")) });
    await expect(download).toBeVisible({ timeout: 90_000 });
    await expectAccessible(page, t("settingsPage.title"));

    const response = await page.request.get((await download.getAttribute("href"))!);
    expect(response.status()).toBe(200);
    const rows = parseCsv(await response.text());
    expect(
      rows.map((row) => ({
        // ClickHouse writes DateTime64 values as "YYYY-MM-DD hh:mm:ss.sss" in UTC.
        timestamp: `${row.timestamp.slice(0, 19).replace(" ", "T")}Z`,
        name: row.name,
        url: `https://${row.hostname}${row.pathname}`,
        environment: row.environment,
      })),
    ).toEqual(ROWS.map((row) => ({ timestamp: row.timestamp, name: row.name, url: row.url, environment: "production" })));
    expect(new Set(rows.map((row) => row.local_date))).toEqual(new Set([OLD, RECENT]));
  });

  await test.step("delete the signup events and see the deletion complete", async () => {
    const form = page.getByRole("form", { name: t("dataDeletions.formLabel") });
    await form.getByLabel(t("dataDeletions.eventName")).fill("signup");
    await form.getByRole("button", { name: t("dataDeletions.create") }).click();
    const dialog = page.getByRole("dialog", { name: t("dataDeletions.confirmTitle") });
    await expect(dialog.getByText(t("dataDeletions.summary", { criteria: t("dataDeletions.summaryEvent", { name: "signup" }) }))).toBeVisible();
    await expectAccessible(page, t("settingsPage.title"));
    await dialog.getByRole("button", { name: t("dataDeletions.confirm") }).click();
    await expect(form.getByRole("status")).toHaveText(t("dataDeletions.requested"));

    // Hidden from reports within a minute, then deleted and verified by the (accelerated) daily run once the caches
    // have expired. The page doesn't follow deletions, which normally take up to a day, so reload it.
    const deletions = page.getByRole("list", { name: t("dataDeletions.listLabel") });
    await expect(async () => {
      await page.reload();
      await expect(deletions.getByText(t("dataStatus.completed"), { exact: true })).toBeVisible({ timeout: 2_000 });
    }).toPass({ intervals: [5_000], timeout: 180_000 });
    await expect(deletions.getByText(/Deleted from live systems/)).toBeVisible();

    await page.goto(`/?site=${site}&range=90d`);
    await expect(statValue(page, t("stats.customEvents"))).toHaveText("0");
    await expect(statValue(page, t("stats.pageviews"))).toHaveText("5");
  });

  await test.step("lower the retention period to a month and see the older data disappear", async () => {
    await page.goto(`/settings?tab=privacy&site=${site}`);
    const retention = page.getByLabel(t("retention.label"));
    await expect(retention).toHaveValue("24");
    await retention.selectOption("1");
    await page.getByRole("button", { name: t("retention.save") }).click();
    const dialog = page.getByRole("dialog", { name: t("retention.lowerTitle", { months: t("retention.monthsOne") }) });
    await expectAccessible(page, t("settingsPage.title"));
    await dialog.getByRole("button", { name: t("retention.lowerConfirm") }).click();
    await expect(page.getByText(t("retention.saved"), { exact: true })).toBeVisible();

    // The stats hide the older data at once, and the retention run deletes it: the last 90 days can no longer be
    // shown, and the last 30 days have only yesterday's visitors.
    await page.goto(`/?site=${site}&range=90d`);
    await expect(page.getByRole("main").getByRole("heading", { name: t("dashboard.invalidRange.title") })).toBeVisible();
    await page.goto(`/?site=${site}&range=30d`);
    await expect(statValue(page, t("stats.visitors"))).toHaveText("2");
    await expect(statValue(page, t("stats.pageviews"))).toHaveText("2");
    await expectAccessible(page, t("app.name"));
  });
});
