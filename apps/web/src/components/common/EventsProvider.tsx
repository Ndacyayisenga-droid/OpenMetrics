"use client";

import { createContext, useContext, useMemo, useState, type ReactNode } from "react";
// TODO(P3-11, #118): replaced by the Event Explorer feed (Phase 3).
import { trackedEvents, type TrackedEvent } from "@/lib/app-data";

interface EventsContextValue {
  events: TrackedEvent[];
  sendTestEvent: (website: string) => TrackedEvent;
}

const EventsContext = createContext<EventsContextValue | null>(null);

/** Client-side event stream shared by the Events and Event Explorer pages. */
export function EventsProvider({ children }: { children: ReactNode }) {
  const [events, setEvents] = useState<TrackedEvent[]>(trackedEvents);

  const value = useMemo<EventsContextValue>(
    () => ({
      events,
      sendTestEvent: (website) => {
        // The mock stream may be dated ahead of the clock; keep test events newest so time filters include them.
        const newest = Math.max(...events.map((e) => Date.parse(e.time)));
        const event: TrackedEvent = {
          id: `test-${Date.now()}`,
          time: new Date(Math.max(Date.now(), newest + 1000)).toISOString(),
          name: "test_event",
          website,
          properties: { source: "dashboard" },
          referrer: "",
          userAgent: typeof navigator === "undefined" ? "" : navigator.userAgent,
          ip: "127.0.0.0",
        };
        setEvents((prev) => [event, ...prev]);
        return event;
      },
    }),
    [events],
  );

  return <EventsContext.Provider value={value}>{children}</EventsContext.Provider>;
}

export function useEvents(): EventsContextValue {
  const ctx = useContext(EventsContext);
  if (!ctx) throw new Error("useEvents must be used within <EventsProvider>");
  return ctx;
}
