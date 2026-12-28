#!/usr/bin/env node
// A stand-in for Stripe in the user journeys (tools/journeys.mjs, apps/web/journeys/billing.spec.ts): the parts of
// Stripe's API the backend calls (StripeClient), and two pages in place of Stripe's hosted Checkout and customer
// portal. Every change of a subscription is sent to the backend's webhook as Stripe sends it: a JSON event with a
// `Stripe-Signature` header signed with the webhook secret. Events are sent before the page redirects, so the
// backend knows the new state when the web app shows it.
//
// Not Stripe: no prices, taxes or payment methods; a subscription is created, its trial ended, cancelled at the
// period's end or at once by the buttons of the pages. State is kept in memory.
//
//   STRIPE_STUB_PORT=12111 STRIPE_STUB_WEBHOOK_URL=http://localhost:18080/api/v1/public/billing/stripe-events \
//   STRIPE_STUB_WEBHOOK_SECRET=whsec_... node tools/stripe-stub.mjs
//
// No dependencies: Node.js built-ins only.

import { createHmac } from "node:crypto";
import { createServer } from "node:http";
import { pathToFileURL } from "node:url";

const DAY = 86_400;

/** Stripe's webhook signature header for a body: `t=<seconds>,v1=<hex HMAC-SHA256 of "t.body">`. */
export function signature(body, secret, timestamp = Math.floor(Date.now() / 1000)) {
  const mac = createHmac("sha256", secret).update(`${timestamp}.${body}`).digest("hex");
  return `t=${timestamp},v1=${mac}`;
}

function escapeHtml(value) {
  return String(value).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

function page(title, body) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>${escapeHtml(title)}</title></head>`
    + `<body><main><h1>${escapeHtml(title)}</h1>${body}</main></body></html>`;
}

function button(action, label) {
  return `<form method="post" action="${escapeHtml(action)}"><button type="submit">${escapeHtml(label)}</button></form>`;
}

async function readBody(request) {
  const chunks = [];
  for await (const chunk of request) chunks.push(chunk);
  return Buffer.concat(chunks).toString("utf8");
}

/**
 * Creates the stub's HTTP server (not listening yet).
 *
 * @param {{ baseUrl: string, webhookUrl: string, webhookSecret: string, now?: () => number, log?: (line: string) => void }} options
 *   baseUrl: the stub's own address, for the pages' links; now: the clock in seconds; log: receives a line per request
 */
export function createStripeStub({ baseUrl, webhookUrl, webhookSecret, now = () => Math.floor(Date.now() / 1000), log = () => {} }) {
  const customers = new Map();
  const sessions = new Map();
  // Portal sessions: the customer and the return address the backend gave, kept here as Stripe keeps them, so a
  // page's address cannot choose where the stub redirects to.
  const portals = new Map();
  const subscriptions = new Map();
  const invoices = [];
  const idempotent = new Map();
  let sequence = 0;
  const id = (prefix) => `${prefix}_journey${++sequence}`;

  async function send(type, object) {
    const body = JSON.stringify({ id: id("evt"), object: "event", type, created: now(), data: { object } });
    const response = await fetch(webhookUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json", "Stripe-Signature": signature(body, webhookSecret, now()) },
      body,
    });
    if (!response.ok) throw new Error(`The webhook answered ${response.status} to ${type}`);
  }

  function invoice(subscription, total) {
    const created = now();
    const record = {
      id: id("in"), object: "invoice", number: `JOURNEY-${String(invoices.length + 1).padStart(4, "0")}`,
      status: "paid", created, total, currency: "eur", customer: subscription.customer,
      subscription: subscription.id,
      hosted_invoice_url: `${baseUrl}/invoices/${invoices.length + 1}`, invoice_pdf: `${baseUrl}/invoices/${invoices.length + 1}.pdf`,
    };
    invoices.unshift(record);
    return record;
  }

  function json(response, status, value) {
    response.writeHead(status, { "Content-Type": "application/json" });
    response.end(JSON.stringify(value));
  }

  function html(response, value) {
    response.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
    response.end(value);
  }

  // Back to the app only: the stub runs next to the journeys' web app, so a return address elsewhere is refused.
  function redirect(response, location) {
    let target;
    try {
      target = new URL(location);
    } catch {
      return json(response, 400, { error: { message: "Invalid return address" } });
    }
    if (!["http:", "https:"].includes(target.protocol) || !["localhost", "127.0.0.1"].includes(target.hostname)) {
      return json(response, 400, { error: { message: "The stub only returns to localhost" } });
    }
    response.writeHead(303, { Location: target.href });
    response.end();
  }

  async function api(request, response, url, form) {
    const path = url.pathname;
    if (request.method === "POST" && path === "/v1/customers") {
      const key = request.headers["idempotency-key"];
      if (key && idempotent.has(key)) return json(response, 200, idempotent.get(key));
      const customer = { id: id("cus"), object: "customer", name: form.get("name"), metadata: { organization_id: form.get("metadata[organization_id]") } };
      customers.set(customer.id, customer);
      if (key) idempotent.set(key, customer);
      return json(response, 200, customer);
    }
    if (request.method === "POST" && path === "/v1/checkout/sessions") {
      if (!customers.has(form.get("customer"))) return json(response, 400, { error: { message: "No such customer" } });
      const session = {
        id: id("cs"), object: "checkout.session", customer: form.get("customer"),
        client_reference_id: form.get("client_reference_id"), price: form.get("line_items[0][price]"),
        trialDays: Number(form.get("subscription_data[trial_period_days]") ?? 0),
        success_url: form.get("success_url"), cancel_url: form.get("cancel_url"),
      };
      sessions.set(session.id, session);
      return json(response, 200, { id: session.id, object: "checkout.session", url: `${baseUrl}/checkout/${session.id}` });
    }
    if (request.method === "POST" && path === "/v1/billing_portal/sessions") {
      if (!customers.has(form.get("customer"))) return json(response, 400, { error: { message: "No such customer" } });
      const session = { id: id("bps"), customer: form.get("customer"), returnUrl: form.get("return_url") ?? "" };
      portals.set(session.id, session);
      return json(response, 200, { id: session.id, object: "billing_portal.session", url: `${baseUrl}/portal/${session.id}` });
    }
    const subscription = path.match(/^\/v1\/subscriptions\/([\w-]+)$/);
    if (request.method === "GET" && subscription) {
      const found = subscriptions.get(subscription[1]);
      return found ? json(response, 200, found) : json(response, 404, { error: { message: "No such subscription" } });
    }
    if (request.method === "GET" && path === "/v1/invoices") {
      const customer = url.searchParams.get("customer");
      const limit = Number(url.searchParams.get("limit") ?? 10);
      return json(response, 200, { object: "list", data: invoices.filter((i) => i.customer === customer).slice(0, limit) });
    }
    return json(response, 404, { error: { message: `The stub does not serve ${request.method} ${path}` } });
  }

  async function pages(request, response, url) {
    const checkout = url.pathname.match(/^\/checkout\/([\w-]+)$/);
    if (checkout) {
      const session = sessions.get(checkout[1]);
      if (!session) return json(response, 404, { error: { message: "No such session" } });
      if (request.method === "GET") {
        const label = session.trialDays > 0 ? `Start the ${session.trialDays}-day trial` : "Subscribe";
        return html(response, page("Test checkout", `<p>Price ${escapeHtml(session.price)}</p>${button(url.pathname, label)}<p><a href="${escapeHtml(session.cancel_url)}">Back</a></p>`));
      }
      const start = now();
      const trialEnd = session.trialDays > 0 ? start + session.trialDays * DAY : null;
      const record = {
        id: id("sub"), object: "subscription", customer: session.customer, status: trialEnd ? "trialing" : "active",
        trial_end: trialEnd, cancel_at_period_end: false, metadata: { organization_id: session.client_reference_id },
        items: { data: [{ price: { id: session.price }, current_period_end: trialEnd ?? start + 30 * DAY }] },
      };
      subscriptions.set(record.id, record);
      if (!trialEnd) await send("invoice.paid", invoice(record, 2900));
      sessions.delete(session.id);
      await send("checkout.session.completed", { id: session.id, object: "checkout.session", customer: session.customer, subscription: record.id, client_reference_id: session.client_reference_id });
      return redirect(response, session.success_url);
    }
    const portal = url.pathname.match(/^\/portal\/([\w-]+)(?:\/(end-trial|cancel|cancel-now))?$/);
    if (portal) {
      const session = portals.get(portal[1]);
      if (!session) return json(response, 404, { error: { message: "No such portal session" } });
      const { customer, returnUrl } = session;
      const record = [...subscriptions.values()].reverse().find((s) => s.customer === customer && s.status !== "canceled");
      if (request.method === "GET") {
        const actions = !record ? "<p>No subscription.</p>" : [
          `<p>Subscription ${escapeHtml(record.id)}: ${escapeHtml(record.status)}${record.cancel_at_period_end ? ", ends at the period's end" : ""}</p>`,
          record.status === "trialing" ? button(`/portal/${session.id}/end-trial`, "End the trial and pay now") : "",
          record.cancel_at_period_end ? "" : button(`/portal/${session.id}/cancel`, "Cancel at the end of the period"),
          button(`/portal/${session.id}/cancel-now`, "Cancel now"),
        ].join("");
        return html(response, page("Test customer portal", `${actions}<p><a href="${escapeHtml(returnUrl)}">Return</a></p>`));
      }
      if (!record) return json(response, 404, { error: { message: "No subscription" } });
      if (portal[2] === "end-trial") {
        record.status = "active";
        record.trial_end = now();
        record.items.data[0].current_period_end = now() + 30 * DAY;
        await send("invoice.paid", invoice(record, 2900));
        await send("customer.subscription.updated", record);
      } else if (portal[2] === "cancel") {
        record.cancel_at_period_end = true;
        await send("customer.subscription.updated", record);
      } else {
        record.status = "canceled";
        await send("customer.subscription.deleted", record);
      }
      return redirect(response, returnUrl);
    }
    return json(response, 404, { error: { message: `The stub does not serve ${request.method} ${url.pathname}` } });
  }

  return createServer(async (request, response) => {
    // One line per request in the journeys' log (journeys-logs/stripe.log).
    response.on("finish", () => log(`${request.method} ${request.url?.split("?")[0]} ${response.statusCode}`));
    try {
      const url = new URL(request.url, baseUrl);
      if (url.pathname === "/health") return json(response, 200, { ok: true });
      const body = request.method === "POST" ? await readBody(request) : "";
      if (url.pathname.startsWith("/v1/")) {
        if (!/^Bearer sk_test_/.test(request.headers.authorization ?? "")) {
          return json(response, 401, { error: { message: "Invalid API key" } });
        }
        return await api(request, response, url, new URLSearchParams(body));
      }
      return await pages(request, response, url);
    } catch (error) {
      json(response, 500, { error: { message: error.message } });
    }
  });
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const port = Number(process.env.STRIPE_STUB_PORT ?? 12111);
  const { STRIPE_STUB_WEBHOOK_URL: webhookUrl, STRIPE_STUB_WEBHOOK_SECRET: webhookSecret } = process.env;
  if (!webhookUrl || !webhookSecret) {
    console.error("Set STRIPE_STUB_WEBHOOK_URL and STRIPE_STUB_WEBHOOK_SECRET.");
    process.exit(2);
  }
  createStripeStub({ baseUrl: `http://localhost:${port}`, webhookUrl, webhookSecret, log: console.log }).listen(port, "127.0.0.1", () => {
    console.log(`Stripe stub on http://localhost:${port}`);
  });
}
