import type { Schemas } from "@openmetrics/api-client";
import type { ExplorerEvent, RejectedEvent } from "@/lib/data/types";

// Kept apart from ./mappers.ts so the Explorer's live stream can map events in the browser without the country list.

/** An Explorer event from the contract's `ExplorerEvent`, as the list endpoint and the stream send it. */
export function toExplorerEvent(event: Schemas["ExplorerEvent"]): ExplorerEvent {
  return {
    id: event.event_id,
    name: event.name,
    environment: event.environment,
    timestamp: event.timestamp,
    receivedAt: event.received_at,
    page: { hostname: event.page.hostname, path: event.page.path },
    referrer: { hostname: event.referrer.hostname, path: event.referrer.path },
    channel: event.channel,
    utm: { ...event.utm },
    country: event.country,
    region: event.region,
    city: event.city,
    browser: event.browser,
    browserVersion: event.browser_version,
    os: event.os,
    osVersion: event.os_version,
    deviceType: event.device_type,
    isBot: event.is_bot,
    properties: { ...event.properties },
    revenue: event.revenue ? { amount: event.revenue.amount, currency: event.revenue.currency } : null,
    schemaVersion: event.schema_version ?? null,
    validationStatus: event.validation_status,
  };
}

/** A rejected or warned event from the contract's `Diagnostic`. */
export function toRejectedEvent(diagnostic: Schemas["Diagnostic"]): RejectedEvent {
  return {
    id: diagnostic.id,
    receivedAt: diagnostic.received_at,
    outcome: diagnostic.outcome,
    code: diagnostic.code,
    eventName: diagnostic.event_name ?? null,
    pointer: diagnostic.pointer ?? null,
    detail: diagnostic.detail ?? null,
    payload: diagnostic.payload,
  };
}
