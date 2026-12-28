# 022. Plans, limits and prices

- **Status:** Accepted
- **Date:** 2026-12-29
- **Related:** issue #382; issues #389 (quota enforcement), #390 (Stripe billing), #398 (website), #404 (pricing interviews); [ARCHITECTURE.md](../ARCHITECTURE.md) sections 11.3 (billing on top of the ledger), 18 (editions) and 21 (decision 8, questions 2 and 3); [docs/validation/phase-5.md](../validation/phase-5.md)

## Context

Phase 5 built everything paid plans need: plans and entitlements in one place (`plans` module, V44), the usage
ledger and billing periods, quota states (soft limit, grace period, hard limit), Stripe checkout, the portal and the
webhook, and a pricing page that lists the plans. What was missing were the numbers. Every organization is on
`early_access`, which has no event allowance, so no quota applies and nothing can be bought.

Four things had to be decided:

1. **Billable events (decision 8 of section 21).** Every event is already counted per environment in
   `usage_daily`, and the quotas keep two scopes: production and every other environment.
2. **Plan structure.** Free tier or trial only (question 3), the pricing model (question 2), the allowances and
   entitlements of each plan, trial length, and yearly billing.
3. **Limit policy.** When owners are warned, how long events are still accepted above an allowance, and when they
   are refused.
4. **Early access.** What happens to organizations that signed up before paid plans exist.

The forces:

- Privacy-friendly analytics is a crowded market with simple, public pricing by monthly pageviews or events. Most
  tools start between about €9 and €19 a month for 10,000 to 100,000 pageviews and charge for every site's traffic
  alike. A pricing model that needs a calculator loses against that.
- Our costs grow with stored and queried events (ClickHouse, backups), not with sites or members. Members, API keys
  and shared links cost almost nothing, but they are what a growing team needs, so they mark the step between plans.
- Developers test their tracking on staging and preview deployments. Charging for those events punishes good
  practice; not counting them at all invites sending production traffic as "staging".
- A free tier is the cheapest way for a small site or a developer to try Open Metrics for longer than a trial, and
  it is where organizations land when a payment fails or a subscription ends, without losing their data.
- Prices should be tested with real users before they are final (#404). The interviews need a draft price list to
  react to, and checkout needs Stripe prices to test against.

## Decision

### Billable events (closes decision 8)

We charge for **events of the `production` environment**: every accepted event (pageview or custom event) counts
once, on the UTC day it was accepted, as `usage_daily` records it. Events of **every other environment** are counted
separately, against a **non-production allowance of a tenth of the plan's event allowance**, included in the price.
They go through the same soft limit, grace period and hard limit, on their own, so a busy staging site never stops
production tracking and the reverse. Rejected events are not billable.

### Pricing model and plans

We price by **monthly production events**, one number per plan. Sites are unlimited on every plan. Team members, API
keys, shared links and requiring two-factor sign-in grow with the plan. There is a **permanent free tier**; paid plans
start with a **14-day trial**.

| Plan (id) | Events a month | Other environments | Team members | API keys | Shared links per site | Require 2FA | Price a month |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Free (`free`) | 10,000 | 1,000 | 2 | 2 | 1 | No | €0 |
| Starter (`starter`) | 100,000 | 10,000 | 5 | 5 | 10 | No | €12 |
| Team (`team`) | 1,000,000 | 100,000 | 20 | 20 | 50 | Yes | €49 |
| Business (`business`) | 5,000,000 | 500,000 | Unlimited | 50 | Unlimited | Yes | €149 |

- Prices are in **euros, VAT excluded**, billed **monthly**. Stripe Tax adds VAT where it applies.
- Above 5 million events a month, or with needs such as SSO, invoices with purchase orders or a custom data
  processing agreement, customers ask us; that is the Phase 7 enterprise offer.
- **Yearly billing** is planned at ten times the monthly price (two months free): €120, €490 and €1,490. It is not
  offered at launch, because `OPENMETRICS_BILLING_PRICES` maps one price to each plan and usage periods are calendar
  months. It comes when interviews or customers ask for it.
- **The trial** is 14 days of the chosen paid plan, once per organization (`trial_used`), with a card entered at
  Stripe. When it ends without a payment, the organization returns to the default plan.
- The plans are rows in `plans` and `entitlements` (V53). Prices are not stored in the database: they are Stripe's,
  and the website listed them from `apps/website/src/lib/launch-plans.ts`, which a test kept equal to V53 (see the
  amendment below).

These prices are a **draft for the pricing interviews** of #404. The pass marks there apply: a price or limit that 3
or more interviewees find unfair or too expensive gets a recorded decision, and the final list is recorded in
docs/validation/phase-5.md before Stripe's live prices are created. Changing a price is a change to Stripe, the
website list and this ADR's table (as an amendment); changing an allowance is a new migration.

### Limit policy

The policy built in #389 stays, with its numbers now decided rather than placeholders:

1. **Soft limit at 80 %** of an allowance (`openmetrics.usage.quota.soft-share: 0.8`): the owners are notified in
   the app and by email, and the dashboard shows a banner.
2. **At 100 %** the **grace period of 7 days** starts (`grace-period: 7d`): owners are notified again, events are
   still accepted, and the banner says when refusal starts.
3. **Hard limit:** if usage is still at or above the allowance when the grace period ends, ingest refuses the
   scope's new events with `429 quota_exceeded` until the next calendar month or a plan with a larger allowance.
   The hard-limit email is sent whatever the owners chose in their preferences.

The same policy applies to every plan, including Free. Nothing above an allowance is billed: prices are flat, and an
organization that keeps reaching its limit is offered the next plan, not an invoice it did not expect.

### Early access

- Until paid plans start, `early_access` stays the default plan: no event allowance, generous member and key limits.
- **When paid plans start** (Stripe's live prices exist and the final price list is recorded), the owner runs
  `db/runbooks/start-paid-plans.sql`: **Free becomes the default**, so new organizations and organizations whose
  paid subscription ends land on Free. Every early-access organization is told by email that early access ends in
  **60 days**, with the plan that fits its usage of the last month.
- **After the 60 days** the owner runs `db/runbooks/end-early-access.sql`: every organization still on early access
  moves to Free from that day. Its next metering run evaluates the quotas against Free, so an organization above
  Free's allowance gets the soft-limit and grace notices before anything is refused. No data is deleted.
- Early-access organizations that subscribe during the notice get the first three months at **half price** (a Stripe
  coupon), as thanks for testing Open Metrics before it was finished.

## Consequences

- Decision 8 and questions 2 and 3 of section 21 are closed. The quota and trial settings are no longer placeholders.
- The pricing page showed the plans and draft prices, so interviewees and early-access users can see what is
  coming; Billing & Usage keeps showing only the plans that are offered (the default plan and the plans with a Stripe
  price).
- The owner still has to create the Stripe products and prices for `starter`, `team` and `business`, the coupon, and
  `OPENMETRICS_BILLING_PRICES=starter:…,team:…,business:…` (issues.md, entry 97), write the 60-day notice email, hold
  the interviews (#404), and run the two runbooks on the chosen days.
- Raw SQL in the runbooks bypasses `Subscriptions.change`, so no `PlanChanged` event is published for the moved
  organizations. That event only re-evaluates quotas earlier; the next metering run does the same.
- Revisit when the interviews end, when conversion is below the pass mark of docs/validation/phase-5.md (fewer than
  1 in 5 active early-access organizations paying after 30 days), when storage cost per event changes noticeably,
  or when customers ask for yearly billing or overage instead of refusal.

## Amendment (2026-12-29)

The website was removed by the owner's decision ([issues.md](../../issues.md), entry 101), and with it the pricing page
and `launch-plans.ts`. The plans, limits and prices above are unchanged; V53 holds the allowances, and the new website's
pricing page lists them from this table.
