import { act, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { PageMain, PageTransitionProvider, usePageTransition } from "@/components/layout/PageTransition";

function Reload({ until }: { until: Promise<void> }) {
  const startTransition = usePageTransition();
  return (
    <button type="button" onClick={() => startTransition(async () => await until)}>
      Reload
    </button>
  );
}

describe("PageTransition", () => {
  it("keeps the page and marks it busy while an update in the page transition is pending", async () => {
    let finish!: () => void;
    const until = new Promise<void>((resolve) => (finish = resolve));
    render(
      <PageTransitionProvider>
        <Reload until={until} />
        <PageMain>
          <p>Current numbers</p>
        </PageMain>
      </PageTransitionProvider>,
    );
    const main = screen.getByRole("main");
    expect(main).toHaveAttribute("aria-busy", "false");
    expect(main).not.toHaveAttribute("data-pending");

    await act(async () => screen.getByRole("button", { name: "Reload" }).click());

    expect(main).toHaveAttribute("aria-busy", "true");
    expect(main).toHaveAttribute("data-pending");
    expect(screen.getByText("Current numbers")).toBeInTheDocument();

    await act(async () => {
      finish();
      await until;
    });
    expect(main).toHaveAttribute("aria-busy", "false");
    expect(main).not.toHaveAttribute("data-pending");
  });

  it("still runs updates as transitions outside the provider, without marking a page busy", async () => {
    render(
      <>
        <Reload until={Promise.resolve()} />
        <PageMain>content</PageMain>
      </>,
    );

    await act(async () => screen.getByRole("button", { name: "Reload" }).click());

    expect(screen.getByRole("main")).toHaveAttribute("aria-busy", "false");
  });
});
