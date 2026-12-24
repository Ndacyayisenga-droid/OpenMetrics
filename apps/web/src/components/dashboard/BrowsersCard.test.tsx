import { render, screen } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { BrowsersCard } from "@/components/dashboard/BrowsersCard";

describe("BrowsersCard", () => {
  it("lists visitors by browser, then by operating system on the second tab", async () => {
    // GIVEN
    render(
      <BrowsersCard
        browsers={[
          { value: "Chrome", share: 61.5 },
          { value: null, share: 38.5 },
        ]}
        os={[{ value: "Linux", share: 100 }]}
      />,
      { wrapper: NuqsTestingAdapter },
    );

    // THEN
    expect(screen.getByText("Chrome")).toBeInTheDocument();
    expect(screen.getByText("61.5%")).toBeInTheDocument();
    expect(screen.getByRole("progressbar", { name: "Unknown" })).toBeInTheDocument();
    expect(screen.queryByText("Linux")).not.toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Operating system" }));

    // THEN
    expect(screen.getByText("Linux")).toBeInTheDocument();
    expect(screen.getByText("100.0%")).toBeInTheDocument();
  });
});
