# Account security

Your password, passkeys and two-factor authentication are managed on your account page at the identity provider. Open it from **Settings → General → Password, passkeys and two-factor authentication**.

Your profile picture is set there too. Open Metrics shows it in the account menu and in **Settings → General** from your next sign-in. Without one, it shows your initial.

## Require two-factor authentication

Owners can require two-factor authentication for everyone in an organization:

1. Set up two-factor authentication for your own account first: an authenticator app, a security key or a passkey.
2. Open **Settings → General** and turn on **Require two-factor authentication**.

From then on, members without a second factor can't open the organization. They see a page that explains why and links to their account page. Once they've set one up, they select **Continue**. They can still leave the organization or open their other organizations.

The change is recorded in the organization's audit log (**Settings → Audit log**). Turn the setting off the same way.

## Sign out other browsers

**Settings → General → Active sessions** lists the browsers you're signed in with, and when each was last active. The browser you're using is marked **This browser**.

- Select **Sign out** next to a browser to sign it out.
- Select **Sign out all other sessions** to sign out everywhere except here, for example after you used a shared computer.

A browser you sign out is signed out within a minute. To sign out the browser you're using, use **Sign out** in the account menu.

## Let support see your analytics

Open Metrics support can't see your analytics unless an owner allows it. When you need help with your numbers:

1. Open **Settings → General → Support access**.
2. Choose one website or **All websites**, how long (1 hour to 7 days), and optionally a note such as your ticket number.
3. Select **Grant access**.

Support can then read that website's numbers: the totals and the top pages, sources, channels, countries and devices. They can't change anything, and they don't see your members' details beyond what they need for your account. Access ends by itself at the time shown. Select **Revoke** to end it sooner.

Every time support looks, it's recorded: the list shows how often and when they last looked, and each look is in the organization's audit log as **Support viewed the analytics**. Owners and admins see the list; only owners grant and revoke access.

## If event collection is suspended

If a website sends abusive traffic, for example automated spam, or the account is used against our terms, Open Metrics can suspend event collection for that website or for the whole organization. The owners get a notification and an email with the reason and what to do, and **Settings → General** shows the notice to every member.

While collection is suspended, new events are refused (`403 ingest_suspended`). You can still sign in, see, export and delete the data you already have. When the suspension is lifted, the owners are notified again and events are collected from then on; events sent while it was suspended aren't recovered.
