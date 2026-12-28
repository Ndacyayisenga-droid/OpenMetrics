import type { Metadata } from "next";
import { LegalPage } from "@/components/LegalPage";

export const metadata: Metadata = { title: "Sub-processors" };

/** The providers that process data for Open Metrics (docs/legal/privacy-assessment.md, section 6). */
const PROVIDERS = [
  { purpose: "Servers", provider: "A hosting provider in the EU", data: "All data Open Metrics stores" },
  {
    purpose: "Sign-in for dashboard users",
    provider: "Zitadel, run by Open Metrics on its own servers",
    data: "Users' email addresses, names and sign-in factors",
  },
  {
    purpose: "Emails to dashboard users",
    provider: "Brevo (Sendinblue SAS, France)",
    data: "Users' email addresses and the emails sent to them",
  },
  {
    purpose: "Payments",
    provider: "Stripe",
    data: "Billing contacts and payment details of paying organizations, from when paid plans start",
  },
];

/** The sub-processors, as far as they are decided. */
export default function Subprocessors() {
  return (
    <LegalPage
      title="Sub-processors"
      covers={[
        "Every provider, its location, and the data it receives",
        "How customers are told before a provider is added or changed",
      ]}
    >
      <h2>Current providers</h2>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th scope="col">Purpose</th>
              <th scope="col">Provider</th>
              <th scope="col">Data it receives</th>
            </tr>
          </thead>
          <tbody>
            {PROVIDERS.map((row) => (
              <tr key={row.purpose}>
                <td>{row.purpose}</td>
                <td>{row.provider}</td>
                <td>{row.data}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="muted">Visitors&apos; pageviews and events are processed on Open Metrics&apos; own servers only.</p>
    </LegalPage>
  );
}
