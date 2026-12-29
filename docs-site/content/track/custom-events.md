# Custom events

A pageview tells you a page was opened. A **custom event** tells you something happened: a sign-up, a click on a
button, a form sent, a video played.

## Send an event

With the script tag:

```js
openmetrics.track("signup");
```

With details (called **properties**):

```js
openmetrics.track("signup", { plan: "pro", seats: 3 });
```

With a package, use its `track` function instead. It works the same way: see
[React, Next.js and Vue](../integrate/frameworks.md).

Your events appear on the **Events** page, with how often each was sent and by how many visitors.

## Examples

=== "Button click"

    ```html
    <button onclick="openmetrics.track('cta_click', { location: 'hero' })">
      Start free trial
    </button>
    ```

=== "Form sent"

    ```js
    document.querySelector("#contact").addEventListener("submit", () => {
      openmetrics.track("contact_form_sent");
    });
    ```

=== "Checkout step"

    ```js
    openmetrics.track("checkout.step", { step: 2, cart: { items: 3 } });
    ```

## Rules for names and properties

| | Rule |
| --- | --- |
| **Event name** | 1 to 120 characters: letters, digits and `_ . : -`. For example `signup` or `checkout.completed`. `pageview` is reserved. |
| **Property values** | Text, numbers, `true`/`false`, `null`, lists of one type, or objects up to 3 levels deep (`cart.items.count`). |
| **Property names** | Start with a letter or `_`, then letters, digits and `_`. Up to 64 characters. |
| **Per event** | At most 50 properties. Text longer than 1,024 characters is cut. |
| **Per website** | At most 500 different event names and 2,000 different property names. Events that would add a new name beyond that are refused. |

!!! danger "No personal data"
    Don't put email addresses, names, phone numbers or user IDs into event names or properties. Open Metrics stores
    properties as you send them.

If a name or property is obviously wrong, `track` returns `false` and prints a warning in the browser console. The
server checks the rest, and you can see every refused event and why in the
[Event Explorer](../use/event-quality.md#event-explorer).

## Sending events before the script has loaded

The script loads with `defer`, so `openmetrics` exists only once the page is ready. To track something earlier, add
this line **before** the snippet. The script sends the queued events as soon as it starts:

```html
<script>
  window.openmetrics = window.openmetrics || { q: [], track: function () { this.q.push(arguments); } };
</script>
```
