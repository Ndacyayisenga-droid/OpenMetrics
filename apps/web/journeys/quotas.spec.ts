import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, emailTo, expectAccessible, signUp, sql } from "./support";

// An organization reaches its event allowance: the soft limit, the grace period and the hard limit, each shown in
// the banner and the notification centre, and then ingest refusing events with 429 quota_exceeded. Quotas count
// the days the usage ledger has closed (until yesterday), so the journey puts the organization on a plan with an
// allowance of 100 events and adds the usage as ledger adjustments for the last closed day, which is what support
// does for a correction. tools/journeys.mjs evaluates quotas every 5 seconds with a 20-second grace period.

const DOMAIN = "quota-shop.localhost";
const ORGANIZATION = "Quota Tester";
const ALLOWANCE = 100;
const BACKEND_URL = process.env.JOURNEYS_BACKEND_URL ?? "http://localhost:18080";

/** The last day the usage ledger has closed (UsageMetering.lastClosedDay: three hours after the UTC day ends). */
function lastClosedDay(): string {
  const day = new Date(Date.now() - 3 * 3_600_000);
  day.setUTCDate(day.getUTCDate() - 1);
  return day.toISOString().slice(0, 10);
}

/** A UUIDv7, as the tracking protocol requires for event IDs: the time in milliseconds, then random bits. */
function uuidv7(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  const time = BigInt(Date.now());
  for (let i = 0; i < 6; i++) bytes[i] = Number((time >> BigInt(8 * (5 - i))) & 0xffn);
  bytes[6] = (bytes[6] & 0x0f) | 0x70;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** Sends one pageview as the website's visitors' browsers do. */
async function sendEvent(page: Page, key: string) {
  return page.request.post(`${BACKEND_URL}/t/v1/events`, {
    headers: { "X-OM-Key": key, Origin: `http://${DOMAIN}`, "Content-Type": "application/json" },
    data: { events: [{ event_id: uuidv7(), name: "pageview", url: `http://${DOMAIN}/pricing` }] },
  });
}

/** Reloads until the quota banner shows this text: the next evaluation is at most a few seconds away. */
async function expectBanner(page: Page, text: RegExp) {
  const banner = page.getByRole("status").filter({ hasText: text });
  await expect(async () => {
    await page.reload();
    await expect(banner).toBeVisible({ timeout: 3_000 });
  }).toPass({ timeout: 60_000 });
  return banner;
}

test("warns at the soft limit, gives a grace period, then refuses events at the hard limit", async ({ page }) => {
  const day = lastClosedDay();
  const today = new Date().toISOString().slice(0, 10);
  test.skip(day.slice(0, 7) !== today.slice(0, 7), "On the first day of a month the last closed day is in the previous period.");

  const { email } = await signUp(page, { firstName: "Quota" });
  const site = await addWebsite(page, DOMAIN);
  const snippet = (await page.getByLabel(`${t("devPage.snippetLabel")}: HTML`).innerText()).trim();
  const key = snippet.match(/data-key="(om_pk_[^"]+)"/)?.[1];
  expect(key, "the tracking key in the snippet").toBeTruthy();
  expect((await sendEvent(page, key!)).status(), "an event below the allowance").toBe(202);

  // A plan with an allowance of 100 production events a month, in force for the whole month.
  const plan = `journey_${Date.now()}`;
  const organization = sql(`
    INSERT INTO plans (id, name) VALUES ('${plan}', 'Journey');
    INSERT INTO entitlements (plan_id, feature, quantity)
      VALUES ('${plan}', 'events', ${ALLOWANCE}), ('${plan}', 'non_production_events', NULL);
    UPDATE subscriptions SET plan_id = '${plan}', starts_on = date_trunc('month', DATE '${today}')::date
      WHERE ends_on IS NULL AND organization_id = (
        SELECT m.organization_id FROM memberships m JOIN users u ON u.id = m.user_id
        WHERE u.email = '${email}' AND m.role = 'owner');
    SELECT organization_id FROM sites WHERE id = '${site}';
  `).split("\n").pop()!;
  expect(organization).toMatch(/^[0-9a-f-]{36}$/);
  const addUsage = (events: number) =>
    sql(`
      INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events, duplicate_events,
        rejected_events, reason)
      VALUES ('${organization}', '${site}', 'production', DATE '${day}', 'adjustment', ${events}, 0, 0, 'User journey');
    `);

  // 85 of 100 events: the soft limit.
  addUsage(85);
  await page.goto(`/?site=${site}`);
  await expectBanner(page, /used 85% of its production event allowance/);
  await expectAccessible(page, t("app.name"));
  const bell = page.getByRole("button", { name: t("notifications.openUnread", { count: "1" }) });
  await expect(async () => {
    await bell.click();
    await expect(page.getByRole("list", { name: t("notifications.title") })).toBeVisible({ timeout: 2_000 });
  }).toPass();
  const notifications = page.getByRole("list", { name: t("notifications.title") });
  await expect(notifications).toContainText(`${ORGANIZATION} used 85% of its production event allowance`);
  await expectAccessible(page, t("app.name"));
  await page.keyboard.press("Escape");

  // 100 of 100: the grace period starts, and events are still accepted.
  addUsage(15);
  await expectBanner(page, /has reached its production event allowance\. Events are still accepted until/);
  expect((await sendEvent(page, key!)).status(), "an event during the grace period").toBe(202);

  // After the grace period: the hard limit, emailed to the owner, and ingest refuses events.
  const hard = await expectBanner(page, /New events are refused until/);
  await expect(hard.getByRole("link", { name: t("quotaBanner.link") })).toHaveAttribute("href", /\/billing$/);
  await expectAccessible(page, t("app.name"));
  await expect.poll(async () => (await emailTo(email)).Subject, { timeout: 30_000 }).toMatch(
    new RegExp(`^${ORGANIZATION}: new events are refused until`),
  );
  // Ingest caches the quota state for 30 seconds.
  let refused: Awaited<ReturnType<typeof sendEvent>> | undefined;
  await expect
    .poll(async () => (refused = await sendEvent(page, key!)).status(), { timeout: 45_000, intervals: [2_000] })
    .toBe(429);
  expect((await refused!.json()).code).toBe("quota_exceeded");
  expect(Number(refused!.headers()["retry-after"]), "Retry-After, until the next month").toBeGreaterThan(0);
});
