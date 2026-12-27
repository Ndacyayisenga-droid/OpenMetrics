import { randomBytes } from "node:crypto";
import AxeBuilder from "@axe-core/playwright";
import { expect, type Locator, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

const MAILPIT_URL = process.env.JOURNEYS_MAILPIT_URL ?? "http://localhost:18025";
const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

/** Fails on serious or critical axe violations of the current page (Zitadel's hosted pages are not ours). */
export async function expectAccessible(page: Page, title: string): Promise<void> {
  // Next.js streams the document title after a navigation; axe's document-title rule must not run before it.
  await expect(page).toHaveTitle(new RegExp(title));
  // Dialogs fade in; colour contrast measured halfway through is wrong. Endless ones (spinners) are left alone.
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(
    violations
      .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
      .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`),
    `serious or critical axe violations on ${page.url()}`,
  ).toEqual([]);
}

/** The verification code Zitadel sent to this address, read from Mailpit's API. */
async function verificationCode(email: string): Promise<string> {
  let code: string | undefined;
  await expect
    .poll(
      async () => {
        const search = await fetch(`${MAILPIT_URL}/api/v1/search?query=${encodeURIComponent(`to:"${email}"`)}`);
        const { messages } = (await search.json()) as { messages: { ID: string }[] };
        if (!messages.length) return undefined;
        const message = (await (await fetch(`${MAILPIT_URL}/api/v1/message/${messages[0].ID}`)).json()) as { Text: string };
        code = message.Text.match(/\(Code ([A-Z0-9]+)\)/)?.[1];
        return code;
      },
      { message: `verification email to ${email}`, timeout: 30_000 },
    )
    .toBeTruthy();
  return code!;
}

/** An email as Mailpit's API gives it. */
export type Email = { ID: string; Subject: string; Text: string; HTML: string; From: { Address: string } };

/** The latest email to this address, waiting for it to arrive in Mailpit. */
export async function emailTo(address: string): Promise<Email> {
  let email: Email | undefined;
  await expect
    .poll(
      async () => {
        const search = await fetch(`${MAILPIT_URL}/api/v1/search?query=${encodeURIComponent(`to:"${address}"`)}`);
        const { messages } = (await search.json()) as { messages: { ID: string }[] };
        if (!messages.length) return false;
        email = (await (await fetch(`${MAILPIT_URL}/api/v1/message/${messages[0].ID}`)).json()) as Email;
        return true;
      },
      { message: `email to ${address}`, timeout: 30_000 },
    )
    .toBe(true);
  return email!;
}

/** The headers of an email, each with its values. */
export async function emailHeaders(email: Email): Promise<Record<string, string[]>> {
  return (await (await fetch(`${MAILPIT_URL}/api/v1/message/${email.ID}/headers`)).json()) as Record<string, string[]>;
}

/**
 * Signs up a new user through the web app's sign-in page and Zitadel's hosted registration (password, email
 * verification code from Mailpit). New users have no website, so the web app sends them to the onboarding.
 */
export async function signUp(page: Page): Promise<{ email: string }> {
  const email = `journey-${Date.now()}-${randomBytes(3).toString("hex")}@example.test`;
  const password = `Journey-${randomBytes(9).toString("base64url")}-9!`;

  await page.goto("/");
  await expect(page).toHaveURL(/\/login/);
  await expectAccessible(page, t("auth.signIn.pageTitle"));
  await page.getByRole("button", { name: t("auth.signIn.button") }).click();

  // Zitadel's hosted login (deploy/zitadel/setup.mjs turns self-registration on).
  // Its buttons do nothing until the page has hydrated, so click until the registration form opens.
  await expect(async () => {
    await page.getByRole("button", { name: "Register new user" }).click();
    await expect(page).toHaveURL(/\/register\?/, { timeout: 2_000 });
  }).toPass({ timeout: 30_000 });
  await page.getByLabel("First name").fill("Journey");
  await page.getByLabel("Last name").fill("Tester");
  await page.getByLabel("E-mail").fill(email);
  await page.getByRole("radio", { name: "Password" }).click();
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(page).toHaveURL(/\/register\/password\?/);
  await page.locator('input[name="password"]').fill(password);
  await page.locator('input[name="confirmPassword"]').fill(password);
  await page.getByRole("button", { name: "Continue" }).click();

  await page.getByRole("textbox", { name: "Code" }).fill(await verificationCode(email));
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(page).toHaveURL(/\/onboarding$/, { timeout: 30_000 });
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("onboarding.title"));
  return { email };
}

/** Adds a website on the onboarding page and returns its id (from `?site=`). */
export async function addWebsite(page: Page, domain: string): Promise<string> {
  await page.getByLabel(t("websitesPage.domainLabel")).fill(domain);
  await page.getByRole("button", { name: t("websitesPage.add") }).click();
  await expect(page).toHaveURL(/\/onboarding\?site=[0-9a-f-]{36}$/);
  // The website picker in the top bar was disabled without a website; axe must not catch it while it changes.
  await expect(page.getByRole("button", { name: `${t("topbar.selectSite")}: ${domain}` })).toBeEnabled();
  return new URL(page.url()).searchParams.get("site")!;
}

/** A card of the page (components/common/Panel.tsx) by its title. */
export function panel(page: Page, title: string): Locator {
  return page.locator('[data-slot="card"]').filter({ has: page.locator('[data-slot="card-title"]', { hasText: title }) });
}

/** The value of a stat card of the dashboard by its label. */
export function statValue(page: Page, label: string): Locator {
  return page.locator('[data-slot="card"]').filter({ has: page.getByRole("heading", { name: label, exact: true }) }).locator("p").first();
}
