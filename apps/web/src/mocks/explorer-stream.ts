import { toExplorerEvent } from "@/lib/data/explorer-mappers";
import { matchesFilters, type ExplorerFilters } from "@/lib/explorer-filters";
import { explorerEvent, NEWEST_STORED } from "@/mocks/explorer";

/** How often the generated stream sends an event; the first one comes after this long too. */
export const MOCK_STREAM_INTERVAL_MS = 2_000;

/**
 * The Explorer's live stream with API_MOCKING=enabled: server-sent events like the backend's `events/stream`, with
 * a new event of the mock site every two seconds (the environment's, name's and filters' only), until the client goes
 * away.
 */
export function mockExplorerStream(
  query: { environment: string | null; eventName: string | null; filters?: ExplorerFilters },
  signal: AbortSignal,
): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  let timer: ReturnType<typeof setInterval> | undefined;
  let sent = 0;
  return new ReadableStream({
    start(controller) {
      controller.enqueue(encoder.encode(": connected\n\n"));
      const stop = () => {
        clearInterval(timer);
        try {
          controller.close();
        } catch {
          // Already closed.
        }
      };
      timer = setInterval(() => {
        for (let attempt = 0; attempt < 6; attempt++) {
          // The seeds are dated at the end of December 2026, maybe ahead of the clock: new events come after them.
          const receivedAt = new Date(Math.max(Date.now(), NEWEST_STORED + (sent + 1) * 1000));
          const event = explorerEvent(sent++, receivedAt, crypto.randomUUID(), query.environment ?? "production");
          if (query.eventName && event.name !== query.eventName) continue;
          if (query.filters && !matchesFilters(toExplorerEvent(event), query.filters)) continue;
          controller.enqueue(encoder.encode(`event: event\nid: ${event.event_id}\ndata: ${JSON.stringify(event)}\n\n`));
          return;
        }
        controller.enqueue(encoder.encode(": heartbeat\n\n"));
      }, MOCK_STREAM_INTERVAL_MS);
      if (signal.aborted) stop();
      else signal.addEventListener("abort", stop, { once: true });
    },
    cancel() {
      clearInterval(timer);
    },
  });
}
