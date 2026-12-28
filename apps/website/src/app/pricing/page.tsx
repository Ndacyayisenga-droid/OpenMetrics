import type { Metadata } from "next";
import { connection } from "next/server";
import { Suspense } from "react";
import { PlanTable } from "@/components/PlanTable";
import { siteConfig } from "@/lib/config";
import { formatPrice, LAUNCH_PLANS } from "@/lib/launch-plans";
import { loadPlans } from "@/lib/plans";

export const metadata: Metadata = { title: "Pricing" };

const LAUNCH_PRICES: Record<string, string> = Object.fromEntries(
  LAUNCH_PLANS.map((plan) => [plan.id, formatPrice(plan.monthlyPriceEur)]),
);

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
  return <PlanTable plans={plans} caption="What each plan includes" />;
}

/** Pricing: the plans and what each includes. */
export default function Pricing() {
  return (
    <main id="main" className="container">
      <h1>Pricing</h1>
      <p className="lead">
        Every plan counts your visitors without cookies and keeps your data in the EU. You pay for the events your
        production websites send each month; staging and other environments get a tenth of that allowance on top, included in the price.
      </p>
      <h2>Plans when paid plans start</h2>
      <PlanTable plans={LAUNCH_PLANS} caption="Plans and prices" prices={LAUNCH_PRICES} />
      <p className="muted">
        Prices in euros per month, VAT excluded, billed monthly. They are a draft and may change before paid plans
        start. Paid plans start with a 14-day trial. Free has no time
        limit. Near an allowance we email you at 80 %, keep accepting events for 7 days after you reach it, and only
        then refuse new ones until the next month or a larger plan. More than 5 million events a month?{" "}
        <a href="/support">Ask us</a>.
      </p>
      <h2>Available now</h2>
      <p>
        Until paid plans start, Open Metrics is available as early access. Early-access organizations are told 60 days
        before their early access ends; then they move to Free unless they choose a plan.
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
