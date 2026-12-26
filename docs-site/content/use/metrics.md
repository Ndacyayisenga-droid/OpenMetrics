# Metrics explained

Every number in Open Metrics, in plain words.

## The main numbers

| Metric | What it means |
| --- | --- |
| **Pageviews** | How many pages were opened. |
| **Visitors** | How many different people visited **each day**, added up over the date range. Someone who visits on three days counts three times. |
| **Average daily visitors** | Visitors divided by the number of days. |
| **Visits** | How many visits started. A visit is one visitor's activity with no break longer than 30 minutes. |
| **Bounce rate** | The share of visits that saw one page and did nothing else. |
| **Visit duration** | The average time from the first to the last event of a visit. Visits with only one event are left out. |
| **Views per visit** | Pageviews in visits divided by visits. |
| **Custom events** | How many events other than pageviews were sent, such as `signup`. |
| **Visitors now** | Different visitors with any activity in the last 5 minutes. |

## Goals and revenue

| Metric | What it means |
| --- | --- |
| **Conversions** | Visits (or visitors) that reached a goal. |
| **Conversion rate** | Conversions divided by all visits (or visitors). |
| **Funnel steps** | Visits that completed the steps of a funnel in order, up to each step. |
| **Revenue** | Gross revenue, refunds, and net revenue (gross minus refunds), in your reporting currency. |

## Where visitors come from

| Metric | What it means |
| --- | --- |
| **Channel** | How a visitor arrived: Paid, Email, Social, Organic search, Referral or Direct. Worked out from the link's UTM parameters and the previous website. |
| **Source** | The `utm_source` of the link, or else the website the visitor came from. |
| **Entry and exit pages** | The first and last page of each visit. |
| **Time on page** | The average time from opening a page to opening the next one. |
| **Countries, regions, cities** | Where visitors are, looked up from their IP address when the event arrives. The country is usually right; region and city are approximate. |

## Why "Visitors" and not "Unique visitors"

Open Metrics recognises a visitor only within one day, on purpose: it has no cookie or stored ID to follow people
across days. So **Visitors** adds up each day's different visitors.

> Alice visits on Monday, Tuesday and Wednesday. Bob visits on Tuesday.
> Daily visitors: 1, 2 and 1. **Visitors = 4**, average daily visitors = 4 ÷ 3 ≈ **1.3**.

This number is honest, and it is higher than a cookie-based "monthly unique visitors" figure for the same traffic.

## Good to know

- **Bots** are left out.
- An event that arrives **twice** is counted once.
- A **day** is a calendar day in your website's timezone, set in its settings.
- Visitor numbers are **estimates**. Several people behind one office network with the same browser can count as one;
  one person on two devices counts as two.

The exact definitions are on the **Metric glossary** page in the app.
