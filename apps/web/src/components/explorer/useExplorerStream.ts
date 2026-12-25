"use client";

import { useEffect, useRef, useState } from "react";
import type { Schemas } from "@openmetrics/api-client";
import { toExplorerEvent } from "@/lib/data/explorer-mappers";
import type { ExplorerEvent } from "@/lib/data/types";

/** How long to wait before opening the stream again after the server refused it (a limit, an outage). */
export const STREAM_RETRY_MS = 30_000;

export type StreamStatus = "connecting" | "live" | "offline";

interface StreamOptions {
  siteId: string;
  environment: string | null;
  eventName: string | null;
  /** Called with each new event. */
  onEvent: (event: ExplorerEvent) => void;
  /** Called when the stream opens again after it was interrupted, so the caller can fill the gap. */
  onReconnect?: () => void;
}

/** The stream's URL on this web server (src/app/(app)/explorer/stream/route.ts). */
export function streamUrl(siteId: string, environment: string | null, eventName: string | null): string {
  const params = new URLSearchParams({ site: siteId });
  if (environment) params.set("environment", environment);
  if (eventName) params.set("event_name", eventName);
  return `/explorer/stream?${params}`;
}

/**
 * Opens the Explorer's server-sent events stream and passes each event on. The browser reconnects by itself after a
 * dropped connection or when the server ends the stream (every 10 minutes); when the server refuses it, the stream is
 * opened again after {@link STREAM_RETRY_MS}.
 */
export function useExplorerStream({ siteId, environment, eventName, onEvent, onReconnect }: StreamOptions): StreamStatus {
  const [status, setStatus] = useState<StreamStatus>("connecting");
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
      source = new EventSource(streamUrl(siteId, environment, eventName));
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
  }, [siteId, environment, eventName]);

  return status;
}
