# Command line tool

The `openmetrics` command checks your events before you ship them, sends test events, and writes TypeScript types
from your event schemas.

```sh
npm install --save-dev @openmetrics/cli
npx openmetrics --help
```

Needs Node.js 18.3 or later.

## Set up

The CLI reads its settings from environment variables, so keys stay out of your shell history:

| Variable | What it is |
| --- | --- |
| `OPENMETRICS_API_KEY` | An [API key](api-keys.md) (`om_sk_…`). **Read event schemas** for `validate` and `pull-types`, **Send events** for `send`. |
| `OPENMETRICS_API` | The API address, during early access `https://api.staging.open-metrics.com`. |
| `OPENMETRICS_TRACKING_KEY` | Your website's tracking key, for `send`. |

## Check events: `validate`

Keep example events in JSON files next to your code:

```json title="events/checkout.json"
[
  { "name": "signup", "properties": { "plan": "pro" } },
  { "name": "checkout.completed", "properties": { "cart": { "total": 49.9 } } }
]
```

Check them against the tracking rules and your website's event schemas:

```sh
npx openmetrics validate events/*.json --site SITE_ID
```

Each problem is printed with the same reason code Open Metrics would return. The command fails (exit code 1) when an
event is wrong, so you can run it in CI:

```yaml title=".github/workflows/events.yml"
- run: npx openmetrics validate events/*.json --site "$OPENMETRICS_SITE"
  env:
    OPENMETRICS_API: ${{ vars.OPENMETRICS_API }}
    OPENMETRICS_API_KEY: ${{ secrets.OPENMETRICS_SCHEMAS_KEY }}
```

## Send test events: `send`

```sh
npx openmetrics send events/*.json
npx openmetrics send --name signup -p plan=pro -p seats=3
```

`--dry-run` shows what would be sent, without sending it.

## TypeScript types: `pull-types`

```sh
npx openmetrics pull-types --site SITE_ID --out src/openmetrics-events.ts
```

Then wrap your `track` function, and a wrong event name or property becomes a type error:

```ts
import { track } from "@openmetrics/tracker";
import { typedTrack } from "./openmetrics-events";

const trackEvent = typedTrack(track);
trackEvent("checkout.completed", { plan: "pro", cart: { total: 49.9 } });
trackEvent("checkout.completed", { plan: "gold" }); // type error
```

Run `pull-types` again whenever a schema changes.
