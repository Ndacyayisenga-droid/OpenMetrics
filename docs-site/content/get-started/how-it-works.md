# How it works

Open Metrics has three parts: a small script on your website, the Open Metrics service that counts, and the
dashboard where you see the numbers.

```text
 Visitor's browser               Open Metrics                          You
┌──────────────────┐   event   ┌─────────────────────────────┐      ┌───────────┐
│ Your page        │ ───────►  │ 1. Check the event          │      │ Dashboard │
│ + tracking script│           │ 2. Count the visitor (hash) │ ───► │ Reports   │
└──────────────────┘           │ 3. Store, without IP address│      │ API       │
                               └─────────────────────────────┘      └───────────┘
```

## 1. The script sends events

When a page loads, the script sends a **pageview**: the page's address and the page the visitor came from. When you
call `track(...)`, it sends a **custom event**, such as `signup`, with the details you add.

The script is under 2 KB, loads without slowing down your page, and sets no cookies. In single-page apps it also
counts every page change.

## 2. Open Metrics checks and counts

Each event is checked as it arrives. Events from domains that are not yours, or with broken data, are refused with a
clear reason, which you can see in the [Event Explorer](../use/event-quality.md).

To count visitors without cookies, Open Metrics computes a **daily visitor hash** from the visitor's IP address and
browser, mixed with a secret that changes every day. The IP address itself is never stored, and because the secret
changes daily, nobody can follow a person from one day to the next. [Privacy](../privacy.md) explains it in detail.

## 3. You see the numbers

Events show up on your dashboard within seconds. You can filter and compare them, build goals and funnels, export
reports, or read the numbers with the [Stats API](../developers/stats-api.md).

## Words you will see

| Word | Meaning |
| --- | --- |
| **Website** | A site you track. It has one or more domains and its own tracking key. |
| **Tracking key** | Starts with `om_pk_`. Public: it goes into your snippet and can only send events, not read them. |
| **API key** | Starts with `om_sk_`. Secret: for your servers, to send events or read statistics. |
| **Pageview** | One page opened by a visitor. |
| **Custom event** | Anything else you track, such as `signup` or `purchase`. |
| **Visit** | One visitor's events with no break longer than 30 minutes. |
| **Environment** | Production, staging and so on: keeps test traffic apart from real traffic. |
