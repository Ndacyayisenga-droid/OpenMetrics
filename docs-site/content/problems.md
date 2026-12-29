<!-- Generated from contracts/reason-codes.yaml by contracts/scripts/problems-page.mjs: do not edit. -->

# Error codes

Every Open Metrics API reports a problem the same way: a JSON body of the type `application/problem+json`
([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457)) with a machine-readable `code`. Programs should switch on
`code`; `title` is the same for every occurrence of a code, and `detail` explains this one.

```json
{
  "type": "https://docs.open-metrics.com/problems/validation_failed",
  "title": "Request has invalid fields",
  "status": 422,
  "code": "validation_failed",
  "detail": "1 field is invalid.",
  "request_id": "01JF3Q8Z5K2M7N9P4R6T8V0X30",
  "errors": [{ "pointer": "/shared", "code": "unknown_member", "detail": "Is not a member of this request body." }]
}
```

The `type` link of each answer opens its code on this page. Quote the `request_id` when you ask for help.
Codes are never renamed; new ones can be added, so handle a code you do not know like any other with the
same HTTP status.

## API errors

Answers of the Management and Stats APIs (`/api/v1`) when a request is refused. The response is problem details with this `code`.

### Request is malformed {#bad_request}

`bad_request` · HTTP 400 · Request refused · Do not retry unchanged

The request could not be parsed, for example invalid JSON or an unknown query parameter.

### Request has invalid fields {#validation_failed}

`validation_failed` · HTTP 422 · Request refused · Do not retry unchanged

One or more fields are invalid. The errors array lists each field as a JSON Pointer with a reason code from this catalogue or a field-level code.

### Authentication required {#unauthenticated}

`unauthenticated` · HTTP 401 · Request refused · Do not retry unchanged

No valid session or API key was sent. Public tracking keys are always refused here, because they can never read data.

### Not allowed {#forbidden}

`forbidden` · HTTP 403 · Request refused · Do not retry unchanged

The caller is authenticated but its role or key scope does not allow this action.

### Support access not granted {#support_access_required}

`support_access_required` · HTTP 403 · Request refused · Do not retry unchanged

Admin API only: staff may read a customer's analytics data only while an owner of the organization has granted support access to the site (Settings, Security). Ask the customer to grant it.

### Account is being deleted {#account_disabled}

`account_disabled` · HTTP 403 · Request refused · Do not retry unchanged

The account's deletion was requested (DELETE /api/v1/me), so every request is refused. Support can cancel the deletion during its grace period; otherwise sign out.

### Two-factor authentication required {#mfa_required}

`mfa_required` · HTTP 403 · Request refused · Do not retry unchanged

The organization requires two-factor authentication and the user has no second factor at the identity provider. Set one up on the account page, then try again. The Admin API answers it to staff who signed in without a second factor.

### Terms not accepted {#terms_not_accepted}

`terms_not_accepted` · HTTP 403 · Request refused · Do not retry unchanged

The user has not accepted the current version of the terms of service. Accept them (POST /api/v1/me/terms, which the dashboard asks for), then try again. API keys are not affected.

### Resource not found {#not_found}

`not_found` · HTTP 404 · Request refused · Do not retry unchanged

The resource does not exist or the caller has no access to it. Both cases return 404 so that resources of other organizations cannot be discovered.

### Endpoint not found {#unknown_endpoint}

`unknown_endpoint` · HTTP 404 · Request refused · Do not retry unchanged

No endpoint serves this path. Check the path and the API version. Unlike not_found, this says nothing about whether a resource exists.

### Request conflicts with the current state {#conflict}

`conflict` · HTTP 409 · Request refused · Do not retry unchanged

For example, a site with this hostname already exists in the organization.

### Subscription still active {#subscription_active}

`subscription_active` · HTTP 409 · Request refused · Do not retry unchanged

An organization that would be deleted (on its own, or with the account of its only member) has a paid subscription that renews. Cancel it under Billing & Usage, then try again; a subscription set to end at the end of its period does not stop the deletion.

### A request with this idempotency key is still running {#idempotency_key_in_use}

`idempotency_key_in_use` · HTTP 409 · Request refused · Retry can help

The first request with this Idempotency-Key has not finished yet, so nothing was done for this one. Send it again unchanged, with the same key, after a moment: it then returns the first request's answer.

### Idempotency key was used for a different request {#idempotency_key_reused}

`idempotency_key_reused` · HTTP 422 · Request refused · Do not retry unchanged

The Idempotency-Key header was already used with a different request body. Use a new key for a new request.

### Query exceeds the cost limit {#query_too_expensive}

`query_too_expensive` · HTTP 422 · Request refused · Do not retry unchanged

The stats query would read too much data. Narrow the date range or remove dimensions.

### Internal error {#internal_error}

`internal_error` · HTTP 500 · Request refused · Retry can help

An unexpected error occurred. The response carries a request_id to quote in a support request; it never contains a stack trace or internal details.

## Tracking requests refused

Answers of the Tracking API (`/t/v1/events`) when the whole request is refused. Nothing was stored.

### Request body is not valid JSON {#invalid_json}

`invalid_json` · HTTP 400 · Request refused · Do not retry unchanged

The body could not be parsed as JSON. Nothing was stored.

### Request does not match the tracking protocol {#invalid_request}

`invalid_request` · HTTP 400 · Request refused · Do not retry unchanged

The request envelope does not match tracking-protocol.schema.json, for example "events" is missing, is not an array or is empty. Problems inside a single event are reported per event instead. Nothing was stored.

### Unsupported content type {#unsupported_media_type}

`unsupported_media_type` · HTTP 415 · Request refused · Do not retry unchanged

The Content-Type is not application/json or text/plain (text/plain is accepted because navigator.sendBeacon cannot set application/json without a CORS preflight). Nothing was stored.

### Request body is too large {#payload_too_large}

`payload_too_large` · HTTP 413 · Request refused · Do not retry unchanged

The body exceeds 32 KB for a browser request or 512 KB for a server batch. Send fewer events per request. Nothing was stored.

### Too many events in one request {#batch_too_large}

`batch_too_large` · HTTP 413 · Request refused · Do not retry unchanged

The request contains more than 100 events. Split it into several requests. Nothing was stored.

### Tracking key is missing {#missing_key}

`missing_key` · HTTP 401 · Request refused · Do not retry unchanged

No public tracking key (key query parameter or header) and no secret API key (Authorization: Bearer) was sent. Nothing was stored.

### Tracking key is not valid {#invalid_key}

`invalid_key` · HTTP 401 · Request refused · Do not retry unchanged

The key is unknown, was rotated or revoked, or belongs to a deleted site; or the secret API key of a server request (Authorization: Bearer) or of a first-party proxy (X-OM-Proxy-Key) is unknown, revoked or of another organization than the site. Copy the current key from the site settings or the API keys page. Nothing was stored.

### API key lacks the required scope {#insufficient_scope}

`insufficient_scope` · HTTP 403 · Request refused · Do not retry unchanged

The secret API key does not have the scope the request needs: events:write to send events (nothing was stored), stats:read to read statistics.

### Origin is not an allowed hostname of the site {#origin_not_allowed}

`origin_not_allowed` · HTTP 403 · Request refused · Do not retry unchanged

The Origin or Referer header does not match any allowed hostname of the site. Add the hostname in the site settings. Nothing was stored.

### No event was accepted {#events_rejected}

`events_rejected` · HTTP 422 · Request refused · Do not retry unchanged

Every event in the request was rejected. The rejected array lists each event by index with its own event-level code. Nothing was stored. When at least one event is accepted the response is 202 instead.

### Too many requests {#rate_limited}

`rate_limited` · HTTP 429 · Request refused · Retry can help

The rate limit for the key, client or user was exceeded. Retry after the number of seconds in the Retry-After header; API responses also carry RateLimit-* headers. Nothing was stored.

### Event quota exceeded {#quota_exceeded}

`quota_exceeded` · HTTP 429 · Request refused · Retry can help

The site's organization stayed above the event allowance of its plan after the grace period: production events count against one allowance, the events of every other environment against another. Retry-After says when the next billing period starts; a plan with a larger allowance lifts the limit sooner. The owners were emailed, and the dashboard shows the same state. Nothing was stored.

### Event collection is suspended {#ingest_suspended}

`ingest_suspended` · HTTP 403 · Request refused · Do not retry unchanged

Staff suspended the event collection of the site, or of every site of its organization, for abuse. The owners were notified with the reason; collection resumes when the suspension is lifted. Nothing was stored.

### Event storage is temporarily unavailable {#storage_unavailable}

`storage_unavailable` · HTTP 503 · Request refused · Retry can help

Events could not be written, so none was accepted. Retry with the same event_id values after the number of seconds in the Retry-After header.

### Service temporarily unavailable {#service_unavailable}

`service_unavailable` · HTTP 503 · Request refused · Retry can help

A dependency such as ClickHouse is unavailable, or the Tracking API is handling as many requests as it allows at once. Retry after the Retry-After header. On the Tracking API nothing was stored; send the same event_id values again.

## Events rejected or warned

One event of a tracking request: an entry of `rejected[]` (the event was not stored) or of `warnings[]` (the event was stored). The Event Explorer and the tracker's debug build show the same codes.

### Event does not match the tracking protocol {#invalid_event}

`invalid_event` · HTTP 422 · Event rejected · Do not retry unchanged

A required field is missing or a field has the wrong type. The pointer names the field. Fields with their own code below use that code instead.

### Event ID is not a valid UUIDv7 {#invalid_event_id}

`invalid_event_id` · HTTP 422 · Event rejected · Do not retry unchanged

event_id must be a UUIDv7, generated once per event and reused on every retry.

### Event name is not valid {#invalid_event_name}

`invalid_event_name` · HTTP 422 · Event rejected · Do not retry unchanged

name must be 1–120 characters from A–Z, a–z, 0–9 and _ . : - The name pageview is reserved for page views and must carry a url.

### Event URL is not on an allowed hostname {#hostname_not_allowed}

`hostname_not_allowed` · HTTP 422 · Event rejected · Do not retry unchanged

The hostname of the event url does not match any allowed hostname of the site.

### Event timestamp is out of range {#timestamp_out_of_range}

`timestamp_out_of_range` · HTTP 422 · Event rejected · Do not retry unchanged

A server SDK sent a timestamp more than 7 days before or more than 5 minutes after the receive time. Browser timestamps are ignored and never cause this code.

### Revenue is not valid {#invalid_revenue}

`invalid_revenue` · HTTP 422 · Event rejected · Do not retry unchanged

revenue.amount must be a decimal with at most 4 decimal places and revenue.currency an ISO 4217 code.

### Too many properties {#property_limit_exceeded}

`property_limit_exceeded` · HTTP 422 · Event rejected · Do not retry unchanged

The event has more than 50 properties after flattening nested objects.

### Properties are nested too deeply {#nesting_too_deep}

`nesting_too_deep` · HTTP 422 · Event rejected · Do not retry unchanged

Property objects are nested more than 3 levels deep.

### Property name is not valid {#invalid_property_name}

`invalid_property_name` · HTTP 422 · Event rejected · Do not retry unchanged

Each segment of a property path must be 1–64 characters, start with a letter or _, and contain only letters, digits and _.

### Property array is not valid {#invalid_array}

`invalid_array` · HTTP 422 · Event rejected · Do not retry unchanged

Arrays may hold at most 50 items, all scalars (string, number, boolean) of one type. Arrays of objects or arrays are not allowed.

### Number is out of range {#number_out_of_range}

`number_out_of_range` · HTTP 422 · Event rejected · Do not retry unchanged

An integer property is outside the signed 64-bit range, or a number is not finite.

### Too many distinct event names {#event_name_limit}

`event_name_limit` · HTTP 422 · Event rejected · Do not retry unchanged

The site already has 500 distinct event names, so events with a new name are refused. Existing names are still accepted. The limit is shown in the dashboard.

### Too many distinct property paths {#property_limit_site}

`property_limit_site` · HTTP 422 · Event rejected · Do not retry unchanged

The site already has 2,000 distinct property paths, so events that introduce a new path are refused. Existing paths are still accepted. The limit is shown in the dashboard.

### String value was truncated {#value_truncated}

`value_truncated` · HTTP 202 · Event stored with a warning · Do not retry unchanged

A string value was longer than 1,024 characters and was cut to 1,024. The event was stored and marked warned.

### Event does not match its schema {#schema_violation}

`schema_violation` · HTTP 422 · Event rejected · Do not retry unchanged

The event breaks its registered schema (missing required property, wrong type, value not in the enum). Rejected when the environment's validation mode is enforce; reported as the warning schema_warning in warn mode.

### Event does not match its schema {#schema_warning}

`schema_warning` · HTTP 202 · Event stored with a warning · Do not retry unchanged

Same check as schema_violation, in an environment whose validation mode is warn. The event was stored and marked warned.

### Event has no schema {#unknown_event}

`unknown_event` · HTTP 422 · Event rejected · Do not retry unchanged

The environment's validation mode is enforce and no schema is registered for this event name.

### Property looks like personal data {#personal_data_suspected}

`personal_data_suspected` · HTTP 202 · Event stored with a warning · Do not retry unchanged

The personal-data guard found a value that looks like an email address, phone number or similar, in a property or in a stored part of a URL (the path or a UTM value of url, the path of referrer). Default mode stores the event and marks it warned; the value is not echoed. With the site's personal-data guard set to block, the event is rejected with personal_data_blocked instead.

### Property looks like personal data {#personal_data_blocked}

`personal_data_blocked` · HTTP 422 · Event rejected · Do not retry unchanged

The personal-data guard found a value that looks like an email address, phone number or similar, in a property or in a stored part of a URL, and the site's guard is set to block. The event was not stored; the value is not echoed.

## Field errors

Entries of the `errors[]` array of a `validation_failed` answer. Each has the `pointer` of the field, such as `/name` or `#/query/range`, and one of these codes.

### Field is required {#required}

`required` · HTTP 422 · Request refused · Do not retry unchanged

The field is missing or null.

### Field has the wrong type {#invalid_type}

`invalid_type` · HTTP 422 · Request refused · Do not retry unchanged

For example, a string was sent where a number is expected.

### Field has an invalid format {#invalid_format}

`invalid_format` · HTTP 422 · Request refused · Do not retry unchanged

The value does not match the expected format, for example a hostname, an IANA timezone or an email address.

### Field is too long {#too_long}

`too_long` · HTTP 422 · Request refused · Do not retry unchanged

The string or list exceeds its maximum length, documented in openapi.yaml.

### Value is listed twice {#duplicate}

`duplicate` · HTTP 422 · Request refused · Do not retry unchanged

A list has the same item more than once where each may appear only once, for example a property path or an allowed value of an event schema.

### Member is not part of the request body {#unknown_member}

`unknown_member` · HTTP 422 · Request refused · Do not retry unchanged

The request body has a member the endpoint does not define, often a misspelt name. Remove it or correct its name; the pointer names the member.

### Field is out of range {#out_of_range}

`out_of_range` · HTTP 422 · Request refused · Do not retry unchanged

The number or date is outside the allowed range, or the value is not one of the allowed values.
