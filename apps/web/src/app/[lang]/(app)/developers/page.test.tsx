import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import DevelopersPage from "@/app/[lang]/(app)/developers/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";

async function renderPage() {
  render(await DevelopersPage({ searchParams: Promise.resolve({}), params: Promise.resolve({ lang: "en" }) }));
}

describe("API & SDKs page", () => {
  it("shows the selected site's tracking snippet with its key", async () => {
    await renderPage();

    expect(screen.getByLabelText("Tracking snippet: HTML")).toHaveTextContent('data-key="om_pk_7Hq2Lx9RtV4mNc8Ws3Jd"');
  });

  it("lists the organization's API keys", async () => {
    await renderPage();

    const keys = screen.getByRole("list", { name: "API keys" });
    expect(keys).toHaveTextContent("Checkout service");
    expect(keys).toHaveTextContent("om_sk_Pw4xC8vN…");
  });

  it("lists the real endpoints and links to the Stats API reference", async () => {
    await renderPage();

    const endpoints = screen.getByRole("link", { name: /\/api\/v1\/sites\/\{site_id\}\/stats\/aggregate/ });
    expect(endpoints).toHaveAttribute("href", "https://docs.open-metrics.com/developers/stats-api/#endpoints");
    expect(endpoints).toHaveAttribute("target", "_blank");
    expect(screen.getByRole("link", { name: /\/t\/v1\/events/ })).toHaveAttribute("href", "https://docs.open-metrics.com/integrate/website/");
    expect(screen.getByRole("link", { name: /^View API Docs/ })).toHaveAttribute("href", "https://docs.open-metrics.com/developers/stats-api/");
    expect(screen.getByRole("link", { name: "Try events in the Playground" })).toHaveAttribute(
      "href",
      "/playground?site=0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
    );
    expect(screen.queryByText("Sample data")).not.toBeInTheDocument();
  });

  it("links to adding a website when there is none", async () => {
    server.use(...createHandlers({ listSites: () => ({ data: [], next_cursor: null }) }));

    await renderPage();

    expect(screen.queryByLabelText("Tracking snippet: HTML")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Add a website" })).toHaveAttribute("href", "/onboarding");
  });
});
