# Reason codes and error format

Every Open Metrics API reports problems in one format, using one list of reason codes:

- the Tracking API (`/t/v1`),
- the Management, Stats and Admin APIs (`/api/v1`, `/internal/admin/v1`),
- from Phase 3, the diagnostics store, the Event Explorer and the tracker debug console.

The same rejected event therefore shows the same code in the API response, the Explorer and the browser console. See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), sections 7.2 and 10.3.

| File | Contents |
| --- | --- |
| [`reason-codes.yaml`](reason-codes.yaml) | The catalogue. For every code it gives the meaning, HTTP status, whether the request or event is rejected or only warned, whether a retry can help, and the phase that introduces it. |
| [`problem-details.schema.json`](problem-details.schema.json) | JSON Schema (2020-12) for the error body, the field and event issues, and the Tracking API's `202` body. |
| [`examples/responses/`](examples/responses) | Example responses that validate against the schema. |

`openapi.yaml` and `tracking-protocol.schema.json` do not copy these shapes. They reference them with `$ref`, for example `problem-details.schema.json#/$defs/ProblemDetails`.

## Problem details (RFC 9457)

Every `4xx` and `5xx` response has the content type `application/problem+json` and this body:

```json
{
  "type": "https://docs.open-metrics.com/problems/quota_exceeded",
  "title": "Event quota exceeded",
  "status": 429,
  "code": "quota_exceeded",
  "detail": "The site reached the event limit of its plan. The limit resets at the start of the next billing period.",
  "request_id": "01JF3Q8Z5K2M7N9P4R6T8V0X30"
}
```

| Member | Required | Rule |
| --- | --- | --- |
| `type` | Yes | `type_base` from the catalogue followed by the code. The URI is stable: it never changes for a code, and it opens the code's section of https://docs.open-metrics.com/problems/ (generated from this catalogue by `scripts/problems-page.mjs`). |
| `title` | Yes | The `title` from the catalogue. It is the same for every occurrence of the code. |
| `status` | Yes | Equals the HTTP status of the response. |
| `code` | Yes | The reason code, equal to the last segment of `type`. Clients switch on this member. |
| `detail` | No | An explanation of this occurrence in plain English. It may name fields and limits. |
| `instance` | No | The resource path, where that helps. |
| `request_id` | Set by the backend on every error | The same value as the `X-Request-Id` header. Quote it in support requests. |
| `errors` | With `validation_failed` | Field errors: `{ pointer, code, detail }`. `pointer` is a JSON Pointer into the request body with its JSON names (for example `/hostnames/0`), or `#/query/<name>`, `#/header/<name>` or `#/path/<name>` for parameters. Every `validation_failed` response has the array, with at most 100 entries; a `detail` never repeats the submitted value. |
| `accepted`, `rejected`, `warnings` | With `events_rejected` | Same meaning as in the `202` body below. Here `accepted` is always `0`. |

Clients must ignore members they do not know (RFC 9457, section 3.2).

## Tracking API responses

Each event in a request is either **accepted** (stored, as defined in ARCHITECTURE.md section 7.3) or **rejected** (not stored). An accepted event can also carry **warnings**.

| Situation | Status | Body |
| --- | --- | --- |
| At least one event accepted | `202` | `TrackingAccepted`: `{ accepted, rejected[], warnings[] }` |
| Every event rejected | `422` | Problem details with code `events_rejected`, plus `accepted: 0`, `rejected[]` and an empty `warnings[]` |
| The whole request refused (body too large, bad key, rate limit, quota, storage down, ...) | `400`, `401`, `403`, `413`, `415`, `429`, `503` | Problem details with the request code. Nothing was stored. |

A partially accepted batch:

```json
{
  "accepted": 2,
  "rejected": [
    {
      "index": 1,
      "event_id": "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5f",
      "code": "nesting_too_deep",
      "pointer": "/events/1/properties/cart/items/first/sku",
      "detail": "Properties may be nested at most 3 levels deep."
    }
  ],
  "warnings": [
    {
      "index": 2,
      "event_id": "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d60",
      "code": "value_truncated",
      "pointer": "/events/2/properties/message",
      "detail": "The value was longer than 1,024 characters and was truncated."
    }
  ]
}
```

Rules for the `rejected[]` and `warnings[]` entries:

- **`index`** is the zero-based position in the request's `events` array. It is always present. **`event_id`** is added when the event had a valid one.
- **One entry per rejected event.** The first rule that fails decides the code. Checks run in this order: protocol shape, event ID, name, hostname, timestamp, revenue, properties, site-wide limits, and (Phase 3) schema. An accepted event can have several warnings.
- **`accepted + rejected.length`** equals the number of events sent. A retry of an event that was already accepted counts as accepted (section 7.4).
- **`warnings[]` holds only `warn` codes; `rejected[]` holds only `reject_event` codes.** Event codes never appear as the top-level `code` of a response.

## Privacy rules

Error responses are logged, shown in browser consoles and, from Phase 3, stored as diagnostics. So they must never contain the data that was sent:

- `title`, `detail` and `pointer` name fields and limits, never values. For example, "`/events/0/properties/email` looks like personal data", not the address itself.
- No IP addresses, user agents, keys, tokens, stack traces or internal hostnames.
- `500` responses contain only the generic title and the `request_id`. Details go to the server log, which follows the same rules.

## Client handling

| Status | What the tracker and SDKs do (ARCHITECTURE.md sections 7.5, 7.6) |
| --- | --- |
| `202` | Done. Debug mode prints rejected events and warnings with their codes. |
| `429`, `503`, network error | Retry with backoff and the same `event_id`s, honouring `Retry-After`. The catalogue marks these codes `retry: true`. |
| `400`, `401`, `403`, `413`, `415`, `422` | Never retry unchanged. Debug mode prints the code and `detail`. |

For writes to the Management API (`Idempotency-Key`, openapi.yaml "Idempotency"): after `409 idempotency_key_in_use`, send the same request again with the same key after a moment; it then returns the first request's answer. After a network error, `429` or `5xx` the same key may be reused too, because no answer was stored for it. Every other answer is stored with the key for 24 hours and replayed, so a request that changes after a `4xx` needs a new key.

**Unknown codes:** new codes can be added without a new API version. A client that gets a code it does not know must handle it like any other code with the same HTTP status. For an unknown code inside `rejected[]` or `warnings[]`, the event is still rejected or still accepted, as the array says.

## Changing the catalogue

- **Adding a code** is a compatible change. Add it to `reason-codes.yaml` with every field filled in, add an example if it introduces a new shape, and mention it in the changelog.
- **A released code is never renamed, removed or reused** for a different meaning. A code that is no longer returned gets `deprecated: true` and stays in the file.
- **Changing a code's HTTP status or outcome** (for example from warn to reject) is a breaking change. It needs a new API version or an opt-in setting, such as the Phase 3 validation mode.
- The limits quoted in `meaning` (32 KB, 50 properties, 1,024 characters, ...) are the proposed defaults from ARCHITECTURE.md section 7.2. If a limit changes, update the catalogue, `tracking-protocol.schema.json` and section 7.2 in the same pull request.
