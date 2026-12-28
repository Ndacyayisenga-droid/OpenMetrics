import type { Metadata } from "next";
import { connection } from "next/server";
import { Suspense } from "react";
import { INCIDENTS, type Incident } from "@/content/incidents";
import { siteConfig } from "@/lib/config";
import { checkComponents, COMPONENTS, overall, type ComponentState } from "@/lib/status";

export const metadata: Metadata = { title: "Status" };

const STATE_LABELS: Record<ComponentState, string> = {
  operational: "Operational",
  down: "Down",
  unchecked: "Not checked",
};

const SUMMARIES: Record<ComponentState, string> = {
  operational: "All systems operational",
  down: "Some systems are down",
  unchecked: "The components are not checked from here",
};

const WHEN = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });

function State({ state }: { state: ComponentState }) {
  return <span className={`state state-${state}`}>{STATE_LABELS[state]}</span>;
}

/** Each component's state, checked when the page is requested. */
async function Components() {
  await connection();
  const config = siteConfig();
  const statuses = await checkComponents({ app: config.statusOrigin, api: config.statusApiOrigin });
  const checkedAt = WHEN.format(new Date());
  return (
    <>
      <p className="status-summary" role="status">
        {SUMMARIES[overall(statuses)]}
      </p>
      <ul className="components" aria-label="Components">
        {statuses.map((status) => (
          <li key={status.id}>
            <div>
              <h3>{status.name}</h3>
              <p>{status.description}</p>
            </div>
            <State state={status.state} />
          </li>
        ))}
      </ul>
      <p className="muted">Checked {checkedAt} UTC. Reload the page to check again.</p>
    </>
  );
}

function IncidentNote({ incident }: { incident: Incident }) {
  const names = incident.components
    .map((id) => COMPONENTS.find((component) => component.id === id)?.name ?? id)
    .join(", ");
  return (
    <li className="card">
      <h3>{incident.title}</h3>
      <p>
        {WHEN.format(new Date(incident.startedAt))} UTC
        {incident.resolvedAt ? ` to ${WHEN.format(new Date(incident.resolvedAt))} UTC` : ", ongoing"} · {names}
      </p>
      <p>{incident.notes}</p>
    </li>
  );
}

/** The status page: each component's state now, and the incident notes. */
export default function Status() {
  return (
    <main id="main" className="container">
      <h1>Status</h1>
      <Suspense fallback={<p className="muted">Checking the components…</p>}>
        <Components />
      </Suspense>
      <section aria-labelledby="incidents">
        <h2 id="incidents">Incidents</h2>
        {INCIDENTS.length === 0 ? (
          <p>No incidents reported.</p>
        ) : (
          <ul className="grid">
            {INCIDENTS.map((incident) => (
              <IncidentNote key={incident.id} incident={incident} />
            ))}
          </ul>
        )}
      </section>
    </main>
  );
}
