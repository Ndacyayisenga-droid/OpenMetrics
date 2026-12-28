# Billing & Usage

See how many events your websites sent this month and what your plan includes. Open **Billing & Usage** in the sidebar.

## Your plan

The **Plan** card shows the plan your organization is on. During early access every organization is on **Early access**: nobody is charged, and there's no limit on events. Prices and payment come later.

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

## What counts as a billable event

An event is billable when Open Metrics accepts and stores it. These don't count:

- events that were rejected, for example because a required property was missing
- duplicates: an event sent again with the same event ID
- bots

An event counts in the month Open Metrics received it, even if it describes something earlier. Deleting events or a website later doesn't change the usage of the days they were received.

If your plan changes during a month, each plan counts for the days it was in force.
