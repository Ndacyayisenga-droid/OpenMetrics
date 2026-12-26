# @openmetrics/cli

The `openmetrics` command for [Open Metrics](https://github.com/Ndacyayisenga-droid/OpenMetrics), the privacy-friendly analytics without cookies. It checks events against your website's event schemas before you ship them, sends events from files or the shell, and writes TypeScript types of your schemas.

## Install

```sh
npm install --save-dev @openmetrics/cli
npx openmetrics --help
```

Node.js 18.3 or later.

## Keys

The CLI uses a secret API key, which an owner or admin creates on API & SDKs. It is read only from the environment, never from an option, so it stays out of shell history and CI logs:

| Variable | |
| --- | --- |
| `OPENMETRICS_API_KEY` | A secret key (`om_sk_…`). `validate --site` and `pull-types` need the scope `schemas:read`; `send` needs `events:write`. |
| `OPENMETRICS_API` | The address of your Open Metrics API, or `--api`. |
| `OPENMETRICS_TRACKING_KEY` | The website's tracking key (`om_pk_…`) for `send`, or `--tracking-key`. It chooses the website and environment. |

Give each key only the scopes it needs: a CI job that validates events needs `schemas:read` only.

## Event files

`validate` and `send` read JSON files (or `-` for standard input) that hold a tracking request (`{"events": [...]}`), an array of events, or one event, in the [tracking protocol](../../contracts/tracking-protocol.schema.json):

```json
[
  { "name": "signup", "properties": { "plan": "pro" } },
  { "name": "checkout.completed", "properties": { "cart": { "total": 49.9 } }, "revenue": { "amount": "49.90", "currency": "EUR" } }
]
```

An event without `event_id` gets a new UUIDv7. Keep the files next to your code as examples of what it sends.

## validate

```sh
npx openmetrics validate events/*.json --site <site-id>
```

Checks every event as ingest would when it arrives:

1. The tracking protocol: members, names, URLs, revenue, and the property rules (names, at most three levels, arrays of one type, at most 50 properties per event, 64-bit integers). Strings over 1,024 characters give the warning `value_truncated`.
2. With `--site`, the website's event schemas: required properties, types, and allowed values, against the event's `schema_version` or the latest version. `--mode enforce` (the default) also rejects events whose name has no schema (`unknown_event`), as an environment in enforce mode does. `--mode warn` reports broken schemas as `schema_warning` and lets unknown names pass. Pageviews are never checked.

Each problem is printed with the reason code and JSON Pointer ingest would return:

```text
events/checkout.json: event 0 (checkout.completed): error schema_violation at /events/0/properties/plan: The property plan has a value that schema version 2 does not allow.
2 events checked against the tracking protocol and the event schemas of site 0193… (enforce): 1 error, 0 warnings.
```

The command exits with 1 when an event has an error, so it can fail a CI job:

```yaml
- run: npx openmetrics validate events/*.json --site "$OPENMETRICS_SITE"
  env:
    OPENMETRICS_API: ${{ vars.OPENMETRICS_API }}
    OPENMETRICS_API_KEY: ${{ secrets.OPENMETRICS_SCHEMAS_KEY }}
```

## send

```sh
npx openmetrics send events/*.json
npx openmetrics send --name signup -p plan=pro -p seats=3 -p cart.total=49.90
npx openmetrics send --name pageview --url https://shop.example.com/pricing
```

Sends events to `POST /t/v1/events` in batches of 100, with the secret key and the tracking key. `-p key=value` adds a property: the value is read as JSON if it parses (`3`, `true`, `["a","b"]`, `"01234"` for a string of digits), and as text otherwise; dotted keys nest. `--schema-version` pins the schema version.

Events without `timestamp` get the time of the command (ingest accepts 7 days back to 5 minutes ahead). Without `context.ip` and `context.user_agent`, ingest counts the events of a day as one visitor, the machine that sent them.

The CLI checks the tracking protocol first and sends nothing if an event breaks it. It retries an answer of 429 or 503 up to three times after `Retry-After`, with the same `event_id`s, so ingest stores each event once. It then prints what ingest rejected or warned about, and exits with 1 if it rejected an event. If a later batch fails, the earlier batches have been sent: send the same file again, because ingest drops events it already has for 15 minutes. `--dry-run` prints the request bodies without sending them.

## pull-types

```sh
npx openmetrics pull-types --site <site-id> --out src/openmetrics-events.ts
```

Writes a TypeScript module from the latest version of each of the website's event schemas:

```ts
export interface OpenMetricsEvents {
  "checkout.completed": {
    cart: {
      total: number;
    };
    /** The plan bought. */
    plan: "free" | "pro";
    seats?: number;
  };
  signup: Record<string, never>;
}
export const schemaVersions = { "checkout.completed": 2, signup: 1 } as const;
export function typedTrack(track) { … }
```

Dotted paths become nested objects, allowed values become literal types, and properties that are not required are optional. `typedTrack` narrows the track function of any Open Metrics SDK to these events:

```ts
import { track } from "@openmetrics/tracker";
import { typedTrack } from "./openmetrics-events";

const trackEvent = typedTrack(track);
trackEvent("checkout.completed", { plan: "pro", cart: { total: 49.9 } });
trackEvent("checkout.completed", { plan: "gold" }); // type error: "gold" is not allowed, cart is missing
```

With `@openmetrics/node`, pass `openMetrics.track.bind(openMetrics)`. The types list only what the schemas declare. Ingest accepts other properties too, but the types don't. Run `pull-types` again after a schema changes; in CI, run it and fail if the file changed.

## Output and exit codes

`--json` prints the result as JSON: the issues of `validate`, or what `send` accepted, rejected and warned about, with the `event_id`s it sent. Exit codes: `0` passed, `1` an event is invalid or was rejected, `2` the command could not run (a wrong option, a missing key, or an error from the API).

## Library

The checks are exported for scripts: `checkProtocol`, `checkSchemas`, `generateTypes`, `parseEvents`, and the `Api` client.
