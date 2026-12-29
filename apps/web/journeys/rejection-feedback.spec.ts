import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";
import { addWebsite, expectAccessible, signUp } from "./support";

// Rejection feedback (docs/ARCHITECTURE.md, Phase 3 testing and definition of done, #127): define a schema, send an
// event that breaks it, and see the same reason code, field and explanation in the three places a developer looks:
// ingest's answer to the request, the browser console of the tracker's debug build, and the Rejected tab of the Event
// Explorer. Each has to show it within REJECTION_FEEDBACK_MS of ingest's answer.
//
// The schema and the enforce mode are set before the website sends anything with its key: ingest caches keys and
// schemas for up to a minute (key-cache-ttl), so a change to a key that is in use applies within that minute.

/** The definition of done's "within seconds": the longest time from ingest's answer to the feedback in each place. */
const REJECTION_FEEDBACK_MS = 10_000;

const SHOP = "shop.localhost";

let shop: Server;
let snippet = "";

test.beforeAll(async () => {
  shop = createServer((_request, response) => {
    response.setHeader("Content-Type", "text/html; charset=utf-8");
    response.end(
      `<!doctype html><html lang="en"><head><title>Shop</title>${snippet}</head><body><h1>Shop</h1></body></html>`,
    );
  });
  await new Promise<void>((resolve) => shop.listen(0, "127.0.0.1", resolve));
});

test.afterAll(async () => {
  await new Promise((resolve) => shop.close(resolve));
});

type Issue = { index: number; event_id: string; code: string; pointer: string; detail: string };

test("shows a schema violation with the same reason code in the API answer, the tracker console and the Explorer", async ({
  page,
  context,
}) => {
  await signUp(page);
  const site = await addWebsite(page, SHOP);
  const regular = (await page.getByLabel(`${t("devPage.snippetLabel")}: HTML`).innerText()).trim();
  const key = regular.match(/data-key="(om_pk_[^"]+)"/)?.[1];
  expect(key, "the website's tracking key in its snippet").toBeTruthy();

  // 1. Define the schema: signup needs plan, free or pro.
  await page.goto(`/schemas/new?site=${site}`);
  await expect(page.getByRole("heading", { name: t("schemas.editor.newTitle"), level: 1 })).toBeVisible();
  await page.getByLabel(t("schemas.editor.eventName")).fill("signup");
  await page.getByRole("button", { name: t("schemas.editor.addProperty") }).click();
  const property = page.getByRole("group").first();
  await property.getByLabel(t("schemas.editor.path")).fill("plan");
  await property.getByRole("switch", { name: t("schemas.editor.required") }).click();
  await property.getByLabel(t("schemas.editor.allowed")).fill("free, pro");
  await expectAccessible(page, t("schemas.editor.newTitle"));
  await page.getByRole("button", { name: t("schemas.editor.save") }).click();
  await expect(page).toHaveURL(/\/schemas\/signup(\?|$)/);
  await expect(page.getByText(t("schemas.versionOf", { version: 1, count: 1 }))).toBeVisible();

  // ...and reject events that break it in production, the environment of the website's snippet.
  await page.goto(`/schemas?site=${site}`);
  const production = page.getByRole("combobox", { name: t("schemas.modeLabel", { environment: "production" }) });
  await production.click();
  await page.getByRole("option", { name: t("schemas.mode.enforce") }).click();
  const enforce = t("schemas.modeSaved", { environment: "production", mode: t("schemas.mode.enforce") });
  await expect(page.getByText(enforce)).toBeVisible();
  await page.reload();
  await expect(production).toContainText(t("schemas.mode.enforce"));

  // 2. The website runs the debug build, whose snippet API & SDKs shows with the website's key.
  await page.goto(`/developers?site=${site}`);
  // A click before the page has hydrated does nothing, so click again until the tab is selected.
  const debugTab = page.getByRole("tab", { name: t("devPage.snippetDebug") });
  await expect(async () => {
    await debugTab.click();
    await expect(debugTab).toHaveAttribute("aria-selected", "true", { timeout: 1_000 });
  }).toPass();
  const debug = (await page.getByLabel(`${t("devPage.snippetLabel")}: ${t("devPage.snippetDebug")}`).innerText()).trim();
  expect(debug).toContain("om.debug.");
  expect(debug).toContain(key!);
  snippet = debug;

  const visitor = await context.newPage();
  const consoleLines: string[] = [];
  visitor.on("console", (message) => consoleLines.push(message.text()));
  const pageview = visitor.waitForResponse(
    (response) =>
      response.url().includes("/t/v1/events") && (response.request().postData() ?? "").includes('"pageview"'),
  );
  await visitor.goto(`http://${SHOP}:${(shop.address() as AddressInfo).port}/pricing`);
  expect((await pageview).status(), "pageviews are never checked against schemas").toBe(202);

  // 3. The website sends an event that breaks the schema.
  const answered = visitor.waitForResponse(
    (response) => response.url().includes("/t/v1/events") && (response.request().postData() ?? "").includes('"signup"'),
  );
  await visitor.evaluate(() =>
    (window as unknown as { openmetrics: { track: (name: string, properties: object) => void } }).openmetrics.track(
      "signup",
      { plan: "gold" },
    ),
  );
  const response = await answered;
  const answeredAt = Date.now();

  // Place 1: ingest's answer.
  expect(response.status()).toBe(422);
  const body = (await response.json()) as { code: string; accepted: number; rejected: Issue[] };
  expect(body.code).toBe("events_rejected");
  expect(body.accepted).toBe(0);
  expect(body.rejected).toHaveLength(1);
  const issue = body.rejected[0]!;
  expect(issue).toMatchObject({
    index: 0,
    code: "schema_violation",
    pointer: "/events/0/properties/plan",
    detail: "The property plan has a value that schema version 1 does not allow.",
  });

  // Place 2: the tracker's console.
  const line = `Open Metrics: "signup" rejected (422): ${issue.code} at ${issue.pointer}: ${issue.detail}`;
  await expect
    .poll(() => consoleLines, { timeout: REJECTION_FEEDBACK_MS, message: "the debug build's console" })
    .toContain(line);
  const inConsoleAfter = Date.now() - answeredAt;
  await visitor.close();

  // Place 3: the Explorer's Rejected tab, opened again until the rejection is there.
  const rejected = page.getByRole("tabpanel", { name: t("explorerPage.tabRejected") });
  const row = rejected.getByRole("row").filter({ hasText: issue.code });
  await expect(async () => {
    await page.goto(`/explorer?site=${site}`);
    await page.getByRole("tab", { name: t("explorerPage.tabRejected") }).click();
    await expect(row).toHaveCount(1, { timeout: 1_000 });
  }).toPass({ timeout: REJECTION_FEEDBACK_MS, intervals: [500] });
  const inExplorerAfter = Date.now() - answeredAt;

  await expect(row).toContainText("signup");
  await expect(row).toContainText(t("explorerPage.outcome.rejected"));
  await expect(row).toContainText(issue.pointer);
  await row.click();
  const details = page
    .locator('[data-slot="card"]')
    .filter({ has: page.locator('[data-slot="card-title"]', { hasText: t("explorerPage.rejectedDetails") }) });
  await expect(details).toContainText(issue.code);
  await expect(details).toContainText(issue.pointer);
  await expect(details).toContainText(issue.detail);
  await expect(details.getByLabel(t("explorerPage.payloadAsSent"))).toContainText(issue.event_id);
  await expect(details.getByLabel(t("explorerPage.payloadAsSent"))).toContainText('"gold"');
  await expectAccessible(page, t("explorerPage.title"));

  // The rejected event is not stored: the Events tab has the pageview only.
  await page.getByRole("tab", { name: t("explorerPage.tabEvents") }).click();
  const events = page.getByRole("table").locator("tbody tr");
  await expect(events).toHaveCount(1);
  await expect(events.first()).toContainText("/pricing");

  test.info().annotations.push({
    type: "rejection feedback",
    description: `console ${inConsoleAfter} ms, Explorer ${inExplorerAfter} ms after ingest's answer (limit ${REJECTION_FEEDBACK_MS} ms)`,
  });
  expect(inConsoleAfter).toBeLessThanOrEqual(REJECTION_FEEDBACK_MS);
  expect(inExplorerAfter).toBeLessThanOrEqual(REJECTION_FEEDBACK_MS);
});
