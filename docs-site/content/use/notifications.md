# Notifications and alerts

Open Metrics tells you when something needs your attention: your organization is close to its plan's limits, a payment failed, your role changed, or a website's traffic or goals moved more than you expect.

## The notification centre

The bell at the top of every page shows how many notifications you haven't read yet. Select it to see your 50 newest notifications.

- Select a notification to go to its cause, such as **Billing & Usage** for a usage warning or the dashboard for a traffic alert. If it belongs to another of your organizations, Open Metrics switches to that organization first.
- Opening a notification marks it as read. **Mark all as read** marks every one.
- The list refreshes every minute while the page is open, so a new notification shows up within a minute.
- Notifications are kept for 90 days.

## Choose how you hear about each kind

Open **Settings**, then the **Notifications** tab. For each kind, choose **Email**, **In the app** (the notification centre), both or neither. A change is saved as soon as you make it.

| Kind | Who gets it |
| --- | --- |
| Most of an event allowance used, grace period started | The organization's owners |
| Events refused after the grace period | The organization's owners. **Required** |
| Trial ends soon, early access ends, payment failed, subscription ended | The organization's owners. **Required** |
| Invited to an organization | You, if you already have an account. In the app only: the invitation itself always comes by email |
| Your role changed | The member whose role changed |
| Traffic and goal alerts | Every member of the organization |

**Required** notifications always come both by email and in the app, because they affect whether your data is counted or whether your plan continues. You can't turn them off.

You get each notification once, even when its cause is checked again later.

## Alerts

Alerts watch a website's production traffic and goals once a day. They're checked each morning, from 06:00 in the website's timezone, against the day before. When an alert fires, every member of the organization is notified, once per alert and day.

The **Alerts** section of **Settings → Notifications** shows the alerts of the website selected at the top. Editors, admins and owners add and delete them; everyone else sees the list. A website can have up to 20 alerts.

| Alert | Fires when |
| --- | --- |
| **Traffic drops** | Visitors or pageviews fall the given percentage or more below the daily average of the 7 days before (1 to 100%) |
| **Traffic spikes** | Visitors or pageviews rise the given percentage or more above the daily average of the 7 days before (1 to 1,000%) |
| **Goal below a number** | A goal had fewer conversions in the day than the given number, counted as the goal counts them (visits or visitors) |

A traffic alert is not checked on days when the 7-day average is under 10, so a new or very quiet website doesn't get alerts for small changes. Deleting a goal also deletes its alerts.
