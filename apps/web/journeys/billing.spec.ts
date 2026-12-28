import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, expectAccessible, signUp, sql } from "./support";

// Billing from sign-up to a downgrade: an owner chooses a plan, starts the trial in Checkout, ends the trial and pays
// in the customer portal (an invoice appears), cancels at the period's end, then cancels at once and is back on the
// free plan. Stripe is tools/stripe-stub.mjs, which tools/journeys.mjs starts: its Checkout and portal pages stand in
// for Stripe's, and it sends the webhook events, signed, before it returns to the app. The plan it sells,
// journey_team (OPENMETRICS_BILLING_PRICES), is created here because plans are configuration (#382).

const PLAN = "Journey Team";
const STRIPE_URL = /^http:\/\/localhost:12111\//;

/** Clicks a button that leaves the app for the Stripe stub, until the page has hydrated and the click navigates. */
async function toStripe(page: Page, name: string) {
  await expect(async () => {
    await page.getByRole("button", { name }).click();
    await expect(page).toHaveURL(STRIPE_URL, { timeout: 5_000 });
  }).toPass({ timeout: 30_000 });
}

/** Presses a button on a Stripe stub page and waits to be back on the billing page. */
async function inStripe(page: Page, name: string) {
  await page.getByRole("button", { name }).click();
  await expect(page).toHaveURL(/\/billing(\?|$)/);
}

test("starts a trial in checkout, pays when it ends, cancels and returns to the free plan", async ({ page }) => {
  sql(`
    INSERT INTO plans (id, name) VALUES ('journey_team', '${PLAN}') ON CONFLICT (id) DO NOTHING;
    INSERT INTO entitlements (plan_id, feature, quantity)
      VALUES ('journey_team', 'events', 1000000), ('journey_team', 'non_production_events', NULL)
      ON CONFLICT DO NOTHING;
  `);
  await signUp(page, { firstName: "Billing" });
  await addWebsite(page, "billing-shop.localhost");

  // Early access, with the plan offered and a trial.
  await page.goto("/billing");
  await expect(page.getByText(t("billingPage.currentPlan", { plan: "Early access" }))).toBeVisible();
  await expect(page.getByText(t("billingPage.trialNote").trim(), { exact: false })).toBeVisible();
  await expectAccessible(page, t("billingPage.title"));

  // Checkout starts the trial; back in the app, the plan has changed.
  await toStripe(page, t("billingPage.subscribe", { plan: PLAN }));
  await expect(page.getByRole("heading", { name: "Test checkout" })).toBeVisible();
  await inStripe(page, "Start the 14-day trial");
  await expect(page).toHaveURL(/\/billing\?checkout=success$/);
  await expect(page.getByText(t("billingPage.checkoutDone"))).toBeVisible();
  await expect(page.getByText(t("billingPage.currentPlan", { plan: PLAN }))).toBeVisible();
  await expect(page.getByText(/^Free trial until /)).toBeVisible();
  await expect(page.getByText(t("billingPage.noInvoices"))).toBeVisible();
  await expectAccessible(page, t("billingPage.title"));

  // The portal ends the trial: the subscription is paid and renews, and the invoice is listed.
  await toStripe(page, t("billingPage.manage"));
  await inStripe(page, "End the trial and pay now");
  await expect(page.getByText(/^Renews on /)).toBeVisible();
  const invoices = page.getByRole("table").filter({ hasText: "JOURNEY-0001" });
  await expect(invoices).toBeVisible();
  await expect(invoices.getByRole("row").filter({ hasText: "JOURNEY-0001" })).toContainText("29.00");
  await expectAccessible(page, t("billingPage.title"));

  // Cancelled at the period's end: still on the plan until then.
  await toStripe(page, t("billingPage.manage"));
  await inStripe(page, "Cancel at the end of the period");
  await expect(page.getByText(/^Cancelled: the subscription ends on /)).toBeVisible();
  await expect(page.getByText(t("billingPage.currentPlan", { plan: PLAN }))).toBeVisible();

  // Cancelled at once: back on the free plan, and the owner is told.
  await toStripe(page, t("billingPage.manage"));
  await inStripe(page, "Cancel now");
  await expect(page.getByText(t("billingPage.currentPlan", { plan: "Early access" }))).toBeVisible();
  const bell = page.getByRole("button", { name: /^Notifications, \d+ unread$/ });
  await expect(async () => {
    await bell.click();
    await expect(page.getByRole("list", { name: t("notifications.title") })).toBeVisible({ timeout: 2_000 });
  }).toPass();
  await expect(page.getByRole("list", { name: t("notifications.title") })).toContainText(
    "The subscription of Billing Tester has ended",
  );
  await expectAccessible(page, t("billingPage.title"));
});
