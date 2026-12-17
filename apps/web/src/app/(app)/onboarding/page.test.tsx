import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import { describe, expect, it } from "vitest";
import OnboardingPage from "@/app/(app)/onboarding/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

async function renderPage(site?: string) {
  const page = await OnboardingPage({ searchParams: Promise.resolve(site ? { site } : {}), params: Promise.resolve({}) });
  render(<NuqsTestingAdapter searchParams={site ? { site } : {}}>{page}</NuqsTestingAdapter>);
}

const step = (name: string) => screen.getByRole("heading", { name: new RegExp(name) }).closest("li")!;

describe("Onboarding page", () => {
  it("starts with adding a website, the later steps still empty", async () => {
    await renderPage();

    expect(within(step("Add your website")).getByRole("textbox", { name: "Domain" })).toBeInTheDocument();
    expect(within(step("Install the tracking script")).queryByRole("tab")).not.toBeInTheDocument();
    expect(within(step("Receive your first event")).queryByRole("status")).not.toBeInTheDocument();
  });

  it("starts with adding a website when the URL names no site of the organization", async () => {
    await renderPage("0193b9f0-0000-7000-8000-000000000000");

    expect(screen.getByRole("textbox", { name: "Domain" })).toBeInTheDocument();
  });

  it("shows the added site's snippet with its tracking key, its hostnames and the first event", async () => {
    await renderPage(siteId);

    expect(within(step("Add your website")).getByText("Added Open Metrics.")).toBeInTheDocument();
    expect(within(step("Add your website")).getByLabelText("Done")).toBeInTheDocument();
    const install = step("Install the tracking script");
    expect(within(install).getByLabelText("Tracking snippet: HTML")).toHaveTextContent('data-key="om_pk_7Hq2Lx9RtV4mNc8Ws3Jd"');
    expect(within(install).getByText(/^Events are accepted from open-metrics\.com\./)).toBeInTheDocument();
    expect(within(install).getByRole("link", { name: "website settings." })).toHaveAttribute(
      "href",
      `/websites/${siteId}/settings?site=${siteId}`,
    );
    expect(within(step("Receive your first event")).getByRole("status")).toHaveTextContent(
      "First event received on Dec 10, 09:12:40 UTC.",
    );
  });

  it("waits for the first event of a new site", async () => {
    server.use(
      ...createHandlers({
        ...seeds,
        getInstallation: () => ({
          status: "waiting_for_events",
          first_event_at: null,
          last_event_at: null,
          events_last_24_hours: 0,
          checked_at: "2026-12-31T22:00:00Z",
        }),
      }),
    );

    await renderPage(siteId);

    expect(within(step("Receive your first event")).getByRole("status")).toHaveTextContent(/^Waiting for the first event/);
  });
});
