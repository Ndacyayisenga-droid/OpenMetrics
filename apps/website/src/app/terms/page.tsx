import type { Metadata } from "next";
import { LegalPage } from "@/components/LegalPage";

export const metadata: Metadata = { title: "Terms of service" };

/** The terms of service. */
export default function Terms() {
  return (
    <LegalPage
      title="Terms of service"
      covers={[
        "Who may use Open Metrics, and what accounts, organizations and roles are",
        "Plans, trials, payment, and what happens when an allowance is used up",
        "Acceptable use, suspension for abuse, and ending the contract",
        "Availability, liability, and changes to these terms",
      ]}
    />
  );
}
