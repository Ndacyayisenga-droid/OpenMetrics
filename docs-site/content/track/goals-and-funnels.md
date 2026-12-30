# Goals and funnels

## Goals

A **goal** is something you want visitors to do, such as reaching the "thank you" page or sending a `signup` event.
Open Metrics counts how many visits (or visitors) reach it: the **conversions**, and the **conversion rate**.

Create goals on the **Goals** page. A goal is reached by either:

- **a page:** a path such as `/thank-you`. Use `*` for any characters, for example `/blog/*`;
- **a custom event:** an event name such as `signup`. A **revenue goal** counts only events that carry revenue.

For each goal you choose whether to count **visits** or **visitors**. For revenue goals, the Goals page and
Reports → Conversions also show the **revenue**: the gross revenue of the events that reached the goal, in your
reporting currency.

Once your website has goals, the dashboard shows a **Conversions** card with all goals together, and
**Reports → Conversions** shows each goal. With a comparison chosen in the top bar, each goal's conversions and revenue
and the Conversions card show their change against the earlier period.

## Funnels

A **funnel** shows how many visits go through a series of steps in order, and where people drop off. For example:

```text
/pricing  →  /signup  →  signup event  →  purchase event
  1,000        420           310               95
```

Create funnels on the **Funnels** page. Each step is a page path (with `*`) or a custom event name. A visit completes
a step when it does it **after** the step before; other things may happen in between.

For each step you see the number of visits, the share of the first step, and the drop-off from the step before.
