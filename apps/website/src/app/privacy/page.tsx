import type { Metadata } from "next";
import { LegalPage } from "@/components/LegalPage";

export const metadata: Metadata = { title: "Privacy policy" };

/** The privacy policy: the data of Open Metrics' own users, and of this website's visitors. */
export default function Privacy() {
  return (
    <LegalPage
      title="Privacy policy"
      covers={[
        "Which data Open Metrics stores about its users (account, organization, billing) and why",
        "How long it is kept, and how to export or delete it",
        "The providers that process it (see sub-processors)",
        "Your rights, and whom to contact",
      ]}
    >
      <h2>This website</h2>
      <p>
        This website sets no cookies, loads nothing from other sites and does not record your IP address.
      </p>
    </LegalPage>
  );
}
