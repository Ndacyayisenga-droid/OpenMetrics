"use client";

import { useEffect, useRef, useState } from "react";
import type { Schemas } from "@openmetrics/api-client";
import { toExplorerEvent } from "@/lib/data/explorer-mappers";
import type { ExplorerEvent } from "@/lib/data/types";
import { filterQuery, NO_FILTERS, type ExplorerFilters } from "@/lib/explorer-filters";

/** How long to wait before opening the stream again after the server refused it (a limit, an outage). */
export const STREAM_RETRY_MS = 30_000;

export type StreamStatus = "connecting" | "live" | "offline";

interface StreamOptions {
  siteId: string;
  environment: string | null;
  eventName: string | null;
  /** The path, country and property filters. */
  filters: ExplorerFilters;
  /** Called with each new event. */
  onEvent: (event: ExplorerEvent) => void;
  /** Called when the stream opens again after it was interrupted, so the caller can fill the gap. */
  onReconnect?: () => void;
}

/** The stream's URL on this web server (src/app/(app)/explorer/stream/route.ts). */
export function streamUrl(siteId: string, environment: string | null, eventName: string | null, filters: ExplorerFilters = NO_FILTERS): string {
  const params = new URLSearchParams({ site: siteId });
  if (environment) params.set("environment", environment);
  if (eventName) params.set("event_name", eventName);
  for (const [name, value] of Object.entries(filterQuery(filters, { window: false }))) params.set(name, value);
  return `/explorer/stream?${params}`;
}

/**
 * Opens the Explorer's server-sent events stream and passes each event on. The browser reconnects by itself after a
 * dropped connection or when the server ends the stream (every 10 minutes); when the server refuses it, the stream is
 * opened again after {@link STREAM_RETRY_MS}.
 */
export function useExplorerStream({ siteId, environment, eventName, filters, onEvent, onReconnect }: StreamOptions): StreamStatus {
  const [status, setStatus] = useState<StreamStatus>("connecting");
  const url = streamUrl(siteId, environment, eventName, filters);
  const handlers = useRef({ onEvent, onReconnect });
  useEffect(() => {
    handlers.current = { onEvent, onReconnect };
  });

  useEffect(() => {
    let source: EventSource | undefined;
    let retry: ReturnType<typeof setTimeout> | undefined;
    let opened = false;
    let closed = false;

    const open = () => {
      source = new EventSource(url);
      source.addEventListener("open", () => {
        if (opened) handlers.current.onReconnect?.();
        opened = true;
        setStatus("live");
      });
      source.addEventListener("event", (message) => {
        try {
          handlers.current.onEvent(toExplorerEvent(JSON.parse((message as MessageEvent<string>).data) as Schemas["ExplorerEvent"]));
        } catch {
          // A malformed message is skipped; the next one may be fine.
        }
      });
      source.addEventListener("error", () => {
        if (closed || !source) return;
        if (source.readyState === EventSource.CLOSED) {
          setStatus("offline");
          source.close();
          retry = setTimeout(open, STREAM_RETRY_MS);
        } else {
          setStatus("connecting");
        }
      });
    };
    open();
    return () => {
      closed = true;
      clearTimeout(retry);
      source?.close();
    };
  }, [url]);

  return status;
}
