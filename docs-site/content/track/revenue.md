# Revenue

Attach an amount and a currency to an event to see how much your website earns.

```js
openmetrics.track(
  "purchase",
  { order: "1042" },
  { revenue: { amount: "49.99", currency: "EUR" } },
);
```

- **Amount:** up to 4 decimal places. Send it as text (`"49.99"`) to keep the exact value.
- **Currency:** an upper-case ISO 4217 code, such as `EUR`, `USD` or `UGX`.

## Refunds

Send an event named `refund` with the refunded amount, on the day of the refund:

```js
openmetrics.track("refund", { order: "1042" }, { revenue: { amount: "49.99", currency: "EUR" } });
```

A negative amount on any other event counts as a refund too.

## Where you see it

**Reports → Conversions** shows gross revenue, refunds and net revenue (gross minus refunds) in your website's
reporting currency, which you choose in the website's settings. Other currencies are converted with the European
Central Bank's rate of that day, and the totals in each original currency are shown too. With a comparison chosen in
the top bar, gross revenue, refunds and net revenue show their change against the earlier period.

!!! note
    Revenue in Open Metrics is for analytics, not for your accounting.
