import type { Metadata } from "next";
import { LegalPage } from "@/components/LegalPage";

export const metadata: Metadata = { title: "Data processing agreement" };

/** The data processing agreement between a customer (controller) and Open Metrics (processor). */
export default function Dpa() {
  return (
    <LegalPage
      title="Data processing agreement"
      covers={[
        "Open Metrics as the processor of your visitors' data, and you as the controller",
        "What is processed: pageviews and events, without cookies and without stored IP addresses",
        "Security measures, sub-processors, and how you are told about changes",
        "Retention, deletion at the end of the contract, and support for your own obligations",
      ]}
    />
  );
}
