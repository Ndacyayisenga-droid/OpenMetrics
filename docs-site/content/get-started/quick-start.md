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
    add that too. To try it on your own computer, add `localhost`.

## 3. Paste the snippet into your pages

The app shows a snippet with your website's key already filled in. It looks like this:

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
    Install the package for your framework instead: see [React, Next.js and Vue](../integrate/frameworks.md).

## 4. Check that it works

Open your website in a browser. Within a few seconds the setup page says **Your website sends events**, and your
visit appears on the dashboard. Later, the **Websites** page shows **Receiving events** for every website that sent
events in the last 24 hours.

Nothing arrives? See [Troubleshooting](../faq.md#nothing-shows-up).

## What next?

- [Track sign-ups, clicks and purchases](../track/custom-events.md)
- [Set up goals and funnels](../track/goals-and-funnels.md)
- [Learn what each number means](../use/metrics.md)
