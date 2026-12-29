# Quick start

Add Open Metrics to your website and see your first visitor in about 5 minutes.

!!! info "Early access"
    During early access, the Open Metrics app runs at
    [staging.open-metrics.com](https://staging.open-metrics.com). It is free while Open Metrics is in early access.

## 1. Create your account

Open the [Open Metrics app](https://staging.open-metrics.com) and choose **Sign in**, then **Register new user**.
Enter your name, email address and a password, then type in the code from the verification email.

## 2. Add your website

After you sign in, the setup guides you. Enter your website's domain, for example `example.com`.

!!! tip
    Open Metrics only accepts events from the domains you add. If your website also answers on `www.example.com`,
    add that too. To try it on your own computer, add `localhost`. A website has 1 to 20 domains; add more later in
    its settings.

## 3. Paste the snippet into your pages

Choose how your website is built: **HTML**, **React**, **Next.js**, **Vue**, **WordPress or another CMS**, or
**Server SDK**. The app then shows the steps for it, with your website's key already filled in. For plain HTML the
snippet looks like this:

```html
<script defer
  src="https://staging.open-metrics.com/s/om.<version>.js"
  integrity="sha384-…"
  crossorigin="anonymous"
  data-key="om_pk_YOUR_KEY"
  data-api="https://api.staging.open-metrics.com"></script>
```

Copy it from the app and paste it into the `<head>` of **every page** of your website. If your website uses a template
or layout file, put it there once.

!!! note "Use React, Next.js or Vue?"
    The guide for your framework shows where the script goes. You can also install the package for your framework:
    see [React, Next.js and Vue](../integrate/frameworks.md).

## 4. Check that it works

Open your website in a browser. Within a few seconds the setup page says **Your website sends events**, and your
visit appears on the dashboard. Later, the **Websites** page shows **Receiving events** for every website that sent
events in the last 24 hours.

Nothing arrives? While it waits, the setup page lists what usually goes wrong (a wrong or old key, a domain you
haven't added, a blocked script, a proxy) with a link to each fix. It also shows events that arrived but were
rejected, with the reason. See also [Troubleshooting](../faq.md#nothing-shows-up).

## What next?

Once the first event arrives, the setup page suggests the next steps: goals, inviting your team, and your privacy
settings.

- [Track sign-ups, clicks and purchases](../track/custom-events.md)
- [Set up goals and funnels](../track/goals-and-funnels.md)
- [Learn what each number means](../use/metrics.md)
