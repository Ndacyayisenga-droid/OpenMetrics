import type { Metadata } from "next";

export const metadata: Metadata = { title: "Features" };

const GROUPS = [
  {
    title: "Understand your traffic",
    items: [
      "Visitors, visits, pageviews, bounce rate and visit duration over any date range, compared with the period before",
      "Where visitors come from: referrers, channels, campaigns (UTM), countries, regions and cities",
      "What they use: devices, browsers and operating systems",
      "A live view of who is on your website right now",
    ],
  },
  {
    title: "Measure what matters",
    items: [
      "Custom events such as sign-ups or purchases, with properties and revenue in your currency",
      "Goals with conversion rates, and funnels that show where people drop off",
      "Segments and filters on every report, custom reports you save, and annotations on your charts",
      "Alerts when traffic or a goal moves more than you expect, by email or in the app",
    ],
  },
  {
    title: "Share and integrate",
    items: [
      "Scheduled email reports, shared dashboards with a link, and CSV or Parquet exports",
      "A Stats API, SDKs for React, Next.js, Vue and Node.js, and a command-line tool",
      "Event schemas that check your events, and a clear reason for every event that was refused",
      "Several websites, environments and teams with roles, in several organizations",
    ],
  },
  {
    title: "Privacy and security",
    items: [
      "No cookies and no stored IP addresses; a visitor is recognized on one day only",
      "Hosted in the EU, with retention you choose and deletion on request",
      "Two-factor sign-in that owners can require, and an audit log of every change",
      "Available in English and German",
    ],
  },
];

/** What Open Metrics does, in groups. */
export default function Features() {
  return (
    <main id="main" className="container">
      <h1>Features</h1>
      <p className="lead">Everything you need to understand your website, nothing that follows your visitors.</p>
      <div className="grid">
        {GROUPS.map((group, index) => (
          <section key={group.title} className="card" aria-labelledby={`group-${index}`}>
            <h2 id={`group-${index}`}>{group.title}</h2>
            <ul>
              {group.items.map((item) => (
                <li key={item}>{item}</li>
              ))}
            </ul>
          </section>
        ))}
      </div>
      <p>
        <a href="/signup" className="button">
          Sign up
        </a>
      </p>
    </main>
  );
}
