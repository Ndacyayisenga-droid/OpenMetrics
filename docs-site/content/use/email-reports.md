# Email reports

Get a website's numbers by email every day, week or month, without opening Open Metrics.

Open **Reports**, then the **Email reports** tab. Only editors, admins and owners see this tab.

## Schedule a report

1. Choose the **report**: one of the standard reports (Overview, Acquisition, Engagement, Locations, Conversions) or one of your [custom reports](custom-reports.md).
2. Choose the **frequency**:
    - **Daily**: the previous day.
    - **Weekly**: the previous week, Monday to Sunday.
    - **Monthly**: the previous calendar month.
3. Enter up to 10 **recipients**, separated by commas or new lines.
4. Select **Schedule report**.

The email goes out at about 06:00 after each period ends, in the website's timezone. Each period is sent once, even across daylight saving time changes. A website can have up to 20 email reports.

## What the email contains

- **Standard reports**: the main numbers with their change on the previous period, and the top 10 values of the report, such as the top sources for Acquisition or the goals for Conversions. They show the production environment.
- **Custom reports**: the report's metrics for the period, or its top values, with its own environment and filters. The report's date range doesn't apply: the email always covers the period that just ended.

Each email has a link that opens the report in Open Metrics.

## Recipients

- **Members of your organization** get the reports right away. A member who leaves the organization stops getting them.
- **Other addresses** first get an email asking them to confirm. They get reports only after they confirm, within 14 days. Until then the list shows them as **Awaiting confirmation**.
- Every report email has an **unsubscribe** link. Whoever uses it stops getting that schedule's emails, and the list shows them as **Unsubscribed** for as long as the address stays on the list.

Confirming and unsubscribing work without an account: the link itself is the proof.

## Change or stop a report

- Select **Edit** to change the report, the frequency or the recipients, then **Save changes**. Removed recipients stop getting emails; recipients who stay keep their status.
- Select **Delete** to stop the report. Emails already sent stay in the recipients' inboxes.

Deleting a custom report also deletes its email reports. Scheduling, changing and deleting an email report is recorded in the audit log.
