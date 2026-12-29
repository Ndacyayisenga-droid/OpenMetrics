# Billing & Usage

See how many events your websites sent this month and what your plan includes. Open **Billing & Usage** in the sidebar.

## Your plan

The **Plan** card shows the plan your organization is on. During early access every organization is on **Early access**: nobody is charged, and there's no limit on events.

When early access is to end, the owners of each early-access organization get an email and a [notification](notifications.md) about 60 days ahead. It gives the day, how many events the organization sent last month and the plan that fits them. After that day the organization is on the free plan unless an owner chooses another one; nothing is deleted. Early-access organizations that subscribe before then get a discount on their first months, applied at checkout.

Once paid plans are offered, owners choose one on the **Plan** card. Open Metrics sends you to Stripe, our payment provider, to enter your payment method, billing address and VAT number; Open Metrics never sees your card or bank details. Your organization's first subscription starts with a free trial. The plan changes as soon as Stripe confirms the subscription, usually within a minute.

**Compare plans** lists what each plan includes: events per month in production and in other environments, members, API keys, shared links and requiring two-factor authentication. Owners choose a plan there.

During a subscription, **Manage billing** opens Stripe's billing portal, where owners change the plan (the price is prorated), update the payment method or billing details, download invoices and cancel. A cancelled subscription runs until the end of the period you paid for; then the organization returns to the free plan and keeps its data.

Owners also see the organization's **Invoices**, newest first, with Stripe's page of each invoice (where a due one can be paid) and its PDF.

If a payment fails, the owners get an email and a [notification](notifications.md), and Stripe tries again over the next days. A few days before a trial ends, they're reminded the same way. If no attempt succeeds, the subscription ends. Only owners can choose or change the plan; other members see it.

Your plan also sets how much you can have of some features:

| Feature | Early access |
| --- | --- |
| Members, open invitations included | 500 |
| API keys | 50 |
| Shared dashboard links per website | 50 |
| Requiring two-factor authentication | Included |

When you reach a limit, Open Metrics tells you so and doesn't add the member, key or link.

## Usage this month

A billing period is a calendar month in UTC. **Usage This Month** shows:

- **Billable events in production**: the events your websites' `production` environment sent this month. If your plan includes a number of events, a bar shows how much of it you've used.
- **Other environments**: the billable events of your other environments, such as staging. They're counted separately and have their own allowance, so testing doesn't use up your production events.
- **At this pace**: where you'll end the month if your websites keep sending as many events a day as they have so far.

Each day is added a few hours after it ends in UTC, so today and possibly yesterday aren't included yet.

## When you reach your allowance

If your plan includes a number of events, production and the other environments are checked separately, a few hours after each day ends:

1. **At 80%** of an allowance, the organization's owners get an email and a banner appears at the top of the app.
2. **At 100%**, a grace period of 7 days starts. Events are still accepted; the owners get an email saying when the grace period ends, and the banner says so too.
3. **After the grace period**, if the organization is still above the allowance, new events of that kind are refused until the next month starts. The tracking endpoint answers `429 quota_exceeded`, and the owners get a last email.

Each of these emails also shows up in the [notification centre](notifications.md). Owners can turn off the first two in **Settings → Notifications**; the last one is required.

Moving to a plan with a larger allowance ends the grace period or the refusal at the next check. Nothing already stored is deleted.

## What counts as a billable event

An event is billable when Open Metrics accepts and stores it. These don't count:

- events that were rejected, for example because a required property was missing
- duplicates: an event sent again with the same event ID
- bots

An event counts in the month Open Metrics received it, even if it describes something earlier. Deleting events or a website later doesn't change the usage of the days they were received.

If your plan changes during a month, each plan counts for the days it was in force.
