import type { Metadata } from "next";
import { connection } from "next/server";
import { Suspense } from "react";
import { PlanTable } from "@/components/PlanTable";
import { siteConfig } from "@/lib/config";
import { loadPlans } from "@/lib/plans";

export const metadata: Metadata = { title: "Pricing" };

/** The plans, read from the backend when the page is requested (and cached for an hour). */
async function Plans() {
  await connection();
  const plans = await loadPlans(siteConfig().backendUrl);
  if (!plans || plans.length === 0) {
    return (
      <p className="notice" role="status">
        The plans can&apos;t be shown right now. Try again later, or sign up to see them in Billing &amp; Usage.
      </p>
    );
  }
  return <PlanTable plans={plans} />;
}

/** Pricing: the plans and what each includes. */
export default function Pricing() {
  return (
    <main id="main" className="container">
      <h1>Pricing</h1>
      <p className="lead">
        Every plan counts your visitors without cookies and keeps your data in the EU. Prices are published here when
        paid plans start; until then, Open Metrics is available as early access.
      </p>
      <Suspense fallback={<p className="muted">Loading the plans…</p>}>
        <Plans />
      </Suspense>
      <p>
        <a href="/signup" className="button">
          Sign up
        </a>
      </p>
    </main>
  );
}
