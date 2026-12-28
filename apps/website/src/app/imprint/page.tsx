import type { Metadata } from "next";
import { LegalPage } from "@/components/LegalPage";

export const metadata: Metadata = { title: "Imprint" };

/** The imprint: who runs Open Metrics. The details are the owner's (issues.md). */
export default function Imprint() {
  return (
    <LegalPage
      title="Imprint"
      covers={[
        "The company that runs Open Metrics: name, legal form and address",
        "Who represents it, and its register entry and VAT number",
        "How to reach us by email",
      ]}
    />
  );
}
