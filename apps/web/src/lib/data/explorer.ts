import { toExplorerEvent, toRejectedEvent } from "@/lib/data/explorer-mappers";
import { getDataSource } from "@/lib/data/source";
import type { ExplorerEventPage, RejectedEvent, RejectedEventPage } from "@/lib/data/types";
import { toEnvironmentQuery } from "@/lib/search-params";

/** Events per page of the Explorer's lists. */
export const EXPLORER_PAGE_SIZE = 50;

export interface ExplorerEventsRequest {
  /** The environment; production when null. */
  environment: string | null;
  /** Only events with this name, or all when null. */
  eventName: string | null;
  /** The `next_cursor` of the previous page, or null for the newest events. */
  cursor: string | null;
}

/** One page of the events of the last 7 days, newest first (`listEvents`). */
export async function getExplorerEvents(siteId: string, request: ExplorerEventsRequest): Promise<ExplorerEventPage> {
  const page = await (await getDataSource()).listExplorerEvents(siteId, {
    ...toEnvironmentQuery(request.environment),
    ...(request.eventName ? { event_name: request.eventName } : {}),
    ...(request.cursor ? { cursor: request.cursor } : {}),
    limit: EXPLORER_PAGE_SIZE,
  });
  return { events: page.data.map(toExplorerEvent), nextCursor: page.next_cursor ?? null };
}

export interface RejectedEventsRequest {
  /** The environment; production when null. */
  environment: string | null;
  /** Only rejected, or only warned, events; both when null. */
  outcome: RejectedEvent["outcome"] | null;
  /** The `next_cursor` of the previous page, or null for the newest. */
  cursor: string | null;
}

/** One page of the rejected and warned events of the last 14 days, newest first (`listDiagnostics`). */
export async function getRejectedEvents(siteId: string, request: RejectedEventsRequest): Promise<RejectedEventPage> {
  const page = await (await getDataSource()).listDiagnostics(siteId, {
    ...toEnvironmentQuery(request.environment),
    ...(request.outcome ? { outcome: request.outcome } : {}),
    ...(request.cursor ? { cursor: request.cursor } : {}),
    limit: EXPLORER_PAGE_SIZE,
  });
  return { events: page.data.map(toRejectedEvent), nextCursor: page.next_cursor ?? null };
}
