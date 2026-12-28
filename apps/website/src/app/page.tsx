import Link from "next/link";

const BENEFITS = [
  {
    title: "No cookies, no consent banner for analytics",
    text: "Nothing is stored on your visitors' devices, and their IP addresses are never stored.",
  },
  {
    title: "A clear dashboard",
    text: "Visitors, visits, pageviews, bounce rate, countries, top pages, devices and browsers, for any date range.",
  },
  {
    title: "Events, goals and revenue",
    text: "Track sign-ups and purchases with your own events, and see conversion rates and funnels.",
  },
  {
    title: "Hosted in the EU",
    text: "Your data stays on servers in the European Union, processed under a data processing agreement.",
  },
];

/** The home page: what Open Metrics is, why, and how to start. */
export default function Home() {
  return (
    <main id="main" className="container">
      <section className="hero">
        <h1>Website analytics without cookies</h1>
        <p className="lead">
          Open Metrics shows you how people use your website: how many visit, where they come from, what they read
          and whether they sign up or buy. Without cookies and without storing their IP addresses.
        </p>
        <div className="actions">
          <a href="/signup" className="button">
            Sign up
          </a>
          <a href="/docs" className="button button-secondary">
            Read the documentation
          </a>
        </div>
      </section>

      <section aria-labelledby="why">
        <h2 id="why">Why Open Metrics</h2>
        <ul className="grid">
          {BENEFITS.map((benefit) => (
            <li key={benefit.title} className="card">
              <h3>{benefit.title}</h3>
              <p>{benefit.text}</p>
            </li>
          ))}
        </ul>
      </section>

      <section aria-labelledby="how">
        <h2 id="how">How it works</h2>
        <ol className="steps">
          <li>Add one line of code to your website, or install the package for React, Next.js or Vue.</li>
          <li>The script, under 2 KB, sends a small message for each pageview and each event you choose to track.</li>
          <li>Open Metrics counts it without storing who the visitor is, and your dashboard shows it within seconds.</li>
        </ol>
        <p>
          See everything it does on the <Link href="/features">features</Link> page, or compare the{" "}
          <Link href="/pricing">plans</Link>.
        </p>
      </section>
    </main>
  );
}
