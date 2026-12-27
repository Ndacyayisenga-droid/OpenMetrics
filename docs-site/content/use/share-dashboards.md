# Share a dashboard

Show a website's numbers to people without an Open Metrics account, such as a client, your board or the public, with a read-only link.

Open **Settings**, then the **Sharing** tab, with the website chosen in the site selector. Only admins and owners can share dashboards (see [Roles](roles.md)).

## Create a link

1. Enter a **name**, so you know later who has the link, such as "Board".
2. Choose the **views to share**:
    - **Traffic**: visitors, visits, pageviews and bounce rate, with their change on the previous period, and the traffic chart.
    - **Sources**: channels and the top sources.
    - **Pages**: the top pages.
    - **Locations**: the top countries.
    - **Devices**: devices, browsers and operating systems.
    - **Goals**: the conversions of each goal.
3. Optionally enter a **password** of at least 8 characters.
4. Optionally choose an **expiry date**, at most a year ahead. The link works until the end of that day.
5. Select **Create link**.

Copy the link right away: it is shown only once. Open Metrics keeps only a fingerprint of it, so nobody can show it again, not even an owner. If you lose it, revoke it and create another.

A website can have up to 50 links.

## What visitors see

The link opens a page with the website's name and the views you chose, nothing else: no menus, filters or other websites. Visitors can switch between the preset date ranges, from today to the last 90 days. The numbers are of the production environment, in the website's timezone.

If the link has a password, visitors enter it once; the browser then remembers it for that link for 12 hours. Too many wrong passwords, or too many visits in a short time, pause the link for a few minutes.

The page is not indexed by search engines and doesn't pass the link on to the sites it links to. Still, anyone who has the link can open it: share it only with the people meant to see it.

## Manage links

The list shows each link's views, whether it has a password, when it expires and when it was last viewed.

Select **Revoke** and confirm to stop a link at once. To change a link's views, password or expiry, revoke it and create a new one.

Creating and revoking links is recorded in the audit log. Deleting the website deletes its links too.
