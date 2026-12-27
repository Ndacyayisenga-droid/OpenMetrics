# Custom reports

Build the report you need, save it, and your whole team sees the same numbers.

Open **Reports**, then the **Custom** tab.

## Build a report

1. Choose the **report type**:
    - **Totals**: numbers over the date range, like the dashboard cards.
    - **Over time**: numbers per day, or per hour for ranges of up to 7 days.
    - **Top values**: the top pages, sources, countries, devices and more, with visitors and pageviews.
2. Choose the **metrics**. Each type offers only the metrics it can show.
3. Add **filters** if you need them, such as *Country is DE* or *Page contains /docs*. A report has its own filters: the filters above the tabs don't apply to it.
4. Choose the **date range**. A preset such as *Last 30 days* moves with the calendar; custom dates stay fixed.
5. Choose the **chart**: numbers, a line or bar chart, or a table.

The preview updates as you go. Its numbers are the ones the other reports and the [Stats API](../developers/stats-api.md) show for the same settings.

## Save, rename, copy and delete

- Enter a name and select **Save report**. A website can have up to 100 reports, each with its own name.
- Open a saved report from the list to change it, then select **Save changes**. To rename it, change the name and save.
- **Save as a copy** saves the report under a new name, for example to try a variation.
- **Delete** removes the report for everyone. The data it shows stays.

Everyone on the team can save reports. You can change and delete the reports you saved; editors, admins and owners can change and delete all of them. Saving, changing and deleting a report is recorded in the audit log.

## Read a report from your own tools

With an [API key](../developers/api-keys.md) that has **Read statistics**, read a saved report's numbers:

```sh
curl "https://api.staging.open-metrics.com/api/v1/sites/SITE_ID/stats/reports/REPORT_ID" \
  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"
```

The report ID is shown under a saved report in the app. The answer has the report's settings and the same numbers as in the app.
