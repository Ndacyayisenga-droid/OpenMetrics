"use client";

import { createContext, useContext, useMemo, useState, type ReactNode } from "react";
import type { Website } from "@/lib/data/types";

interface SitesContextValue {
  sites: Website[];
  selected: string;
  select: (domain: string) => void;
  add: (domain: string) => void;
  remove: (domain: string) => void;
}

const SitesContext = createContext<SitesContextValue | null>(null);

/**
 * Client-side store for tracked websites, shared by the top bar and the Websites page. Starts
 * with the sites loaded on the server; adding and removing are local until the API is wired.
 *
 * TODO(P1-11, #41): replace with the sites API and the selected site in the URL.
 */
export function SitesProvider({ initialSites, children }: { initialSites: Website[]; children: ReactNode }) {
  const [sites, setSites] = useState<Website[]>(initialSites);
  const [selected, setSelected] = useState(initialSites[0]?.domain ?? "");

  const value = useMemo<SitesContextValue>(
    () => ({
      sites,
      selected,
      select: setSelected,
      add: (domain) =>
        setSites((prev) => [
          ...prev,
          { domain, addedOn: new Date().toISOString().slice(0, 10), events: 0, active: true },
        ]),
      remove: (domain) => {
        setSites((prev) => prev.filter((s) => s.domain !== domain));
        setSelected((cur) => (cur === domain ? (sites.find((s) => s.domain !== domain)?.domain ?? "") : cur));
      },
    }),
    [sites, selected],
  );

  return <SitesContext.Provider value={value}>{children}</SitesContext.Provider>;
}

export function useSites(): SitesContextValue {
  const ctx = useContext(SitesContext);
  if (!ctx) throw new Error("useSites must be used within <SitesProvider>");
  return ctx;
}
