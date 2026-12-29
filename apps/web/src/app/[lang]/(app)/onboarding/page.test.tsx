import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import { describe, expect, it } from "vitest";
import OnboardingPage from "@/app/[lang]/(app)/onboarding/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

async function renderPage(site?: string, framework?: string) {
  const params = { ...(site ? { site } : {}), ...(framework ? { framework } : {}) };
  const page = await OnboardingPage({ searchParams: Promise.resolve(params), params: Promise.resolve({ lang: "en" }) });
  render(<NuqsTestingAdapter searchParams={params}>{page}</NuqsTestingAdapter>);
}

const waiting = () =>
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

const step = (name: string) => screen.getByRole("heading", { name: new RegExp(name) }).closest("li")!;

describe("Onboarding page", () => {
  it("starts with adding a website, the later steps still empty", async () => {
    await renderPage();

    expect(within(step("Add your website")).getByRole("textbox", { name: "Domain" })).toBeInTheDocument();
    expect(within(step("Install the tracking script")).queryByRole("navigation")).not.toBeInTheDocument();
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

  it("waits for the first event of a new site and explains what usually goes wrong", async () => {
    waiting();

    await renderPage(siteId);

    const check = step("Receive your first event");
    expect(within(check).getByRole("status")).toHaveTextContent(/^Waiting for the first event/);
    expect(within(check).getByText("No event yet? What usually goes wrong")).toBeInTheDocument();
    expect(within(check).getByText(/^The script must carry om_pk_7Hq2Lx9RtV4mNc8Ws3Jd\./)).toBeInTheDocument();
    expect(within(check).getByText(/^Events are accepted only from open-metrics\.com\./)).toBeInTheDocument();
    expect(within(check).getByRole("link", { name: /^Check your proxy/ })).toHaveAttribute("href", "https://docs.open-metrics.com/integrate/proxy/#check");
    expect(within(check).queryByRole("heading", { name: "Next steps" })).not.toBeInTheDocument();
  });

  it("shows the events ingest rejected while waiting", async () => {
    waiting();

    await renderPage(siteId);

    const rejected = within(step("Receive your first event")).getByRole("region", { name: "Events arrived but were rejected" });
    expect(within(rejected).getAllByRole("listitem").length).toBeGreaterThan(0);
    expect(within(rejected).getByRole("link", { name: "See rejected events in the Event Explorer" })).toHaveAttribute(
      "href",
      `/explorer?site=${siteId}`,
    );
  });

  it("suggests the next steps once the first event arrived", async () => {
    await renderPage(siteId);

    const check = step("Receive your first event");
    expect(within(check).getByRole("heading", { name: "Next steps" })).toBeInTheDocument();
    expect(within(check).getByRole("link", { name: "Set up goals" })).toHaveAttribute("href", `/goals?site=${siteId}`);
    expect(within(check).getByRole("link", { name: "Invite your team" })).toHaveAttribute("href", `/settings?site=${siteId}&tab=team`);
    expect(within(check).getByRole("link", { name: "Check privacy settings" })).toHaveAttribute(
      "href",
      `/settings?site=${siteId}&tab=privacy`,
    );
    expect(within(check).queryByText("No event yet? What usually goes wrong")).not.toBeInTheDocument();
  });

  it.each([
    ["react", "React", "React", "Render <Analytics /> once"],
    ["next", "Next.js", "Next.js", "Put the script in your root layout"],
    ["vue", "Vue", "Vue", "Add these lines to main.ts"],
    ["cms", "WordPress or another CMS", "WordPress", "WordPress: add this"],
    ["server", "Server SDK", "Node.js", "Create a secret API key"],
  ])("shows the %s guide with the site's key", async (framework, label, code, text) => {
    await renderPage(siteId, framework);

    const install = step("Install the tracking script");
    const picker = within(install).getByRole("navigation", { name: "How your website is built" });
    expect(within(picker).getByRole("link", { name: label })).toHaveAttribute("aria-current", "true");
    expect(within(picker).getByRole("link", { name: "HTML" })).toHaveAttribute(
      "href",
      `/onboarding?site=${siteId}&framework=html`,
    );
    expect(within(install).getByText(text, { exact: false })).toBeInTheDocument();
    expect(within(install).getByLabelText(`Tracking snippet: ${code}`)).toHaveTextContent("om_pk_7Hq2Lx9RtV4mNc8Ws3Jd");
  });

  it("shows the HTML guide for an unknown framework", async () => {
    await renderPage(siteId, "cobol");

    expect(within(step("Install the tracking script")).getByRole("link", { name: "HTML" })).toHaveAttribute("aria-current", "true");
  });
});
