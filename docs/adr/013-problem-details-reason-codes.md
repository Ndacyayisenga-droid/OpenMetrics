# 013. Problem-details reason codes shared by all APIs and diagnostics

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 7.2 and 10.3; [contracts/reason-codes.md](../../contracts/reason-codes.md); issues #28 and #148

## Context

The Tracking API rejects whole requests (bad key, body too large, rate limit, storage down) and individual events (invalid name, too many properties). The Management, Stats and Admin APIs return validation, authorization and conflict errors. From Phase 3, the diagnostics store, the Event Explorer and the tracker debug console show why events were rejected or warned.

If each surface invented its own error shape and wording, a developer would see different messages for the same problem in the API response, the Explorer and the browser console, and clients would parse human-readable text. Errors would also drift between the backend, the contract and the documentation.

## Decision

- Every `4xx` and `5xx` response uses **RFC 9457 problem details** with the content type `application/problem+json`, the members `type`, `title`, `status`, `code`, optional `detail` and `instance`, and `request_id` (equal to the `X-Request-Id` header).
- **One catalogue of reason codes**, `contracts/reason-codes.yaml`, is shared by the Tracking API, the other APIs and the Phase 3 diagnostics. Each code has its scopes (request, event, api, field), outcome (reject request, reject event, warn), HTTP status, whether a retry can help, the phase that introduces it, a constant title and its meaning.
- **Codes are stable**: `snake_case`, never renamed or reused once released. The `type` URI is `https://docs.open-metrics.com/problems/` followed by the code and will point to the code's documentation page. Clients switch on `code`, never on `title` or `detail`.
- `validation_failed` carries field errors (`errors[]` with JSON Pointers); partially or fully rejected tracking batches list events by index with their codes (`rejected[]`, `warnings[]`).
- The shapes live in `contracts/problem-details.schema.json`; `openapi.yaml` and the tracking schema reference them with `$ref` instead of copying them ([ADR 007](007-contract-first.md)).
- CI checks that every example response matches the schema and the catalogue and that every code the tracking schema can detect has an invalid example. The backend maps exceptions to catalogue codes in one place (`ApiExceptionHandler`).

## Consequences

- The same rejected event shows the same code and title everywhere, and documentation pages are keyed by code.
- Adding an error means adding a catalogue entry first, with its example; removing or renaming one is a breaking change.
- `title` never contains request data, so errors can be logged and reported without leaking personal data; `detail` must follow the same rule.
- The backend currently returns `validation_failed` without field-level `errors[]`; issue #148 adds them.
