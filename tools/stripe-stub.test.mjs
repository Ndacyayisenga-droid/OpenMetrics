// node --test tools/stripe-stub.test.mjs
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { createServer } from "node:http";
import { after, before, test } from "node:test";
import { createStripeStub, signature } from "./stripe-stub.mjs";

const SECRET = "whsec_test";
const KEY = { Authorization: "Bearer sk_test_journeys" };
let stub;
let webhook;
let base;
const events = [];

function listen(server) {
  return new Promise((resolve) => server.listen(0, "127.0.0.1", () => resolve(`http://127.0.0.1:${server.address().port}`)));
}

before(async () => {
  webhook = createServer(async (request, response) => {
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    events.push({ body: Buffer.concat(chunks).toString("utf8"), signature: request.headers["stripe-signature"] });
    response.end("{}");
  });
  const webhookUrl = await listen(webhook);
  stub = createStripeStub({ baseUrl: "http://stub.test", webhookUrl, webhookSecret: SECRET });
  base = await listen(stub);
});

after(() => {
  stub.close();
  webhook.close();
});

async function post(path, form, headers = KEY) {
  return fetch(`${base}${path}`, { method: "POST", headers: { ...headers, "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams(form), redirect: "manual" });
}

async function get(path) {
  return (await fetch(`${base}${path}`, { headers: KEY })).json();
}

function lastEvent() {
  return JSON.parse(events.at(-1).body);
}

test("signs a body as Stripe does", () => {
  const expected = createHmac("sha256", SECRET).update("1700000000.{}").digest("hex");
  assert.equal(signature("{}", SECRET, 1700000000), `t=1700000000,v1=${expected}`);
});

test("refuses API calls without a test secret key", async () => {
  assert.equal((await post("/v1/customers", { name: "Acme" }, {})).status, 401);
  assert.equal((await post("/v1/customers", { name: "Acme" }, { Authorization: "Bearer sk_live_x" })).status, 401);
});

test("returns the same customer for the same idempotency key", async () => {
  const headers = { ...KEY, "Idempotency-Key": "customer-1" };
  const first = await (await post("/v1/customers", { name: "Acme" }, headers)).json();
  const second = await (await post("/v1/customers", { name: "Acme" }, headers)).json();
  assert.match(first.id, /^cus_/);
  assert.equal(second.id, first.id);
});

test("runs a trial, the first payment, a cancellation at the period's end and one at once, with signed events", async () => {
  const customer = await (await post("/v1/customers", { name: "Trial Ltd" })).json();
  const session = await (await post("/v1/checkout/sessions", {
    customer: customer.id, client_reference_id: "org-1", "line_items[0][price]": "price_team",
    "subscription_data[trial_period_days]": "14", success_url: "http://localhost:3200/billing?checkout=success", cancel_url: "http://localhost:3200/billing",
  })).json();
  assert.equal(session.url, `http://stub.test/checkout/${session.id}`);

  // Checkout: a trialing subscription, the completed session sent signed, then back to the app.
  const page = await (await fetch(`${base}/checkout/${session.id}`)).text();
  assert.match(page, /Start the 14-day trial/);
  const checkout = await post(`/checkout/${session.id}`, {}, {});
  assert.equal(checkout.status, 303);
  assert.equal(checkout.headers.get("location"), "http://localhost:3200/billing?checkout=success");
  const completed = lastEvent();
  assert.equal(completed.type, "checkout.session.completed");
  const [, timestamp, mac] = events.at(-1).signature.match(/^t=(\d+),v1=([0-9a-f]+)$/);
  assert.equal(mac, createHmac("sha256", SECRET).update(`${timestamp}.${events.at(-1).body}`).digest("hex"));
  const trialing = await get(`/v1/subscriptions/${completed.data.object.subscription}`);
  assert.equal(trialing.status, "trialing");
  assert.equal(trialing.items.data[0].price.id, "price_team");
  assert.ok(trialing.trial_end > Date.now() / 1000 + 13 * 86_400);
  assert.equal((await get(`/v1/invoices?customer=${customer.id}&limit=24`)).data.length, 0);

  // The portal: the trial ends with a paid invoice.
  const portal = await (await post("/v1/billing_portal/sessions", { customer: customer.id, return_url: "http://localhost:3200/billing" })).json();
  const portalPath = new URL(portal.url).pathname;
  assert.match(await (await fetch(`${base}${portalPath}`)).text(), /End the trial and pay now/);
  // The return address comes from the session, not from the page's address.
  const ended = await post(`${portalPath}/end-trial?return_url=${encodeURIComponent("https://example.org/")}`, {}, {});
  assert.equal(ended.headers.get("location"), "http://localhost:3200/billing");
  assert.deepEqual(events.slice(-2).map((e) => JSON.parse(e.body).type), ["invoice.paid", "customer.subscription.updated"]);
  assert.equal((await get(`/v1/subscriptions/${trialing.id}`)).status, "active");
  const invoices = (await get(`/v1/invoices?customer=${customer.id}&limit=24`)).data;
  assert.equal(invoices.length, 1);
  assert.equal(invoices[0].status, "paid");

  // Cancelled at the period's end, then at once.
  await post(`${portalPath}/cancel`, {}, {});
  assert.equal((await get(`/v1/subscriptions/${trialing.id}`)).cancel_at_period_end, true);
  await post(`${portalPath}/cancel-now`, {}, {});
  assert.equal(lastEvent().type, "customer.subscription.deleted");
  assert.equal((await get(`/v1/subscriptions/${trialing.id}`)).status, "canceled");
});

test("subscribes without a trial with a paid invoice", async () => {
  const customer = await (await post("/v1/customers", { name: "Paid Ltd" })).json();
  const session = await (await post("/v1/checkout/sessions", {
    customer: customer.id, "line_items[0][price]": "price_team", success_url: "http://localhost:3200/ok", cancel_url: "http://localhost:3200/no",
  })).json();
  await post(`/checkout/${session.id}`, {}, {});
  const subscription = await get(`/v1/subscriptions/${lastEvent().data.object.subscription}`);
  assert.equal(subscription.status, "active");
  assert.equal((await get(`/v1/invoices?customer=${customer.id}`)).data.length, 1);
});

test("returns only to localhost", async () => {
  const customer = await (await post("/v1/customers", { name: "Elsewhere Ltd" })).json();
  const session = await (await post("/v1/checkout/sessions", {
    customer: customer.id, "line_items[0][price]": "price_team", success_url: "https://example.org/ok", cancel_url: "https://example.org/no",
  })).json();
  assert.equal((await post(`/checkout/${session.id}`, {}, {})).status, 400);
});

test("answers 404 for what it does not serve", async () => {
  assert.equal((await fetch(`${base}/v1/refunds`, { headers: KEY })).status, 404);
  assert.equal((await fetch(`${base}/checkout/cs_unknown`)).status, 404);
  assert.equal((await fetch(`${base}/portal/bps_unknown`)).status, 404);
});
