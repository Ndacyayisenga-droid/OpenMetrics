"use client";

import { createContext, use, useContext, useMemo, useState, type ReactNode } from "react";
import type { Website } from "@/lib/data/types";

interface SitesContextValue {
  sites: Website[];
  selected: string;
  select: (domain: string) => void;
  add: (domain: string) => void;
  remove: (domain: string) => void;
}

interface SitesState {
  sitesPromise: Promise<Website[]>;
  added: Website[];
  removed: ReadonlySet<string>;
  selected: string | null;
  setAdded: (update: (prev: Website[]) => Website[]) => void;
  setRemoved: (update: (prev: ReadonlySet<string>) => ReadonlySet<string>) => void;
  setSelected: (domain: string | null) => void;
}

const SitesContext = createContext<SitesState | null>(null);

/**
 * Client-side store for tracked websites, shared by the top bar and the Websites page. It takes
 * the sites as a promise from the server, so the layout does not wait for them; components that
 * read the sites suspend until they arrive. Adding and removing are local until the API is wired.
 *
 * TODO(P1-11, #41): replace with the sites API and the selected site in the URL.
 */
export function SitesProvider({ sitesPromise, children }: { sitesPromise: Promise<Website[]>; children: ReactNode }) {
  const [added, setAdded] = useState<Website[]>([]);
  const [removed, setRemoved] = useState<ReadonlySet<string>>(new Set());
  const [selected, setSelected] = useState<string | null>(null);

  const state = useMemo<SitesState>(
    () => ({ sitesPromise, added, removed, selected, setAdded, setRemoved, setSelected }),
    [sitesPromise, added, removed, selected],
  );

  return <SitesContext.Provider value={state}>{children}</SitesContext.Provider>;
}

/** The sites and the selected site. Suspends until the sites have loaded. */
export function useSites(): SitesContextValue {
  const state = useContext(SitesContext);
  if (!state) throw new Error("useSites must be used within <SitesProvider>");
  const loaded = use(state.sitesPromise);
  const { added, removed, setAdded, setRemoved, setSelected } = state;

  const sites = [...loaded, ...added].filter((s) => !removed.has(s.domain));
  const selected = state.selected !== null && sites.some((s) => s.domain === state.selected) ? state.selected : (sites[0]?.domain ?? "");

  return {
    sites,
    selected,
    select: setSelected,
    add: (domain) => {
      setRemoved((prev) => new Set([...prev].filter((d) => d !== domain)));
      if (loaded.some((s) => s.domain === domain)) return;
      setAdded((prev) => [...prev, { domain, addedOn: new Date().toISOString().slice(0, 10), events: 0, active: true }]);
    },
    remove: (domain) => {
      setAdded((prev) => prev.filter((s) => s.domain !== domain));
      setRemoved((prev) => new Set(prev).add(domain));
    },
  };
}
