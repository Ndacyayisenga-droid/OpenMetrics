# Staging and test environments

Keep test traffic out of your real numbers by giving your staging or development site its own environment.

1. Open your website's **settings** in the app.
2. Under **Tracking key**, add an environment, for example `staging`.
3. Each environment has **its own tracking key**. Use the staging key in your staging site's snippet.

Events from that key are stored apart from production. The dashboard and the reports show **production** until you
pick another environment in the menu next to the date range. The choice is kept in the page's address, so a link you
share shows the same environment. A website can have up to 10 environments.

Each environment can also have its own [event schema mode](../use/event-quality.md#event-schemas), so you can check
events strictly on staging before you do it in production.
