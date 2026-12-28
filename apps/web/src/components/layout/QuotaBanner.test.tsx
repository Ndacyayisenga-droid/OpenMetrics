import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { QuotaNoticeBanner } from "@/components/layout/QuotaBanner";
import type { QuotaNotice } from "@/lib/data/quota";

const notice = (changes: Partial<QuotaNotice>): QuotaNotice => ({
  state: "soft",
  scope: "production",
  events: 850_000,
  allowance: 1_000_000,
  graceEndsAt: null,
  refusedUntil: null,
  ...changes,
});

describe("QuotaNoticeBanner", () => {
  it("warns at the soft limit with the share used", () => {
    render(<QuotaNoticeBanner notice={notice({})} />);

    expect(screen.getByRole("status")).toHaveTextContent(
      "Your organization has used 85% of its production event allowance this month.",
    );
    expect(screen.getByRole("link", { name: "See usage and plan" })).toHaveAttribute("href", "/billing");
  });

  it("says until when events are accepted in the grace period", () => {
    render(<QuotaNoticeBanner notice={notice({ state: "grace", scope: "non_production", events: 120_000, allowance: 100_000, graceEndsAt: "2026-12-27T04:00:00Z" })} />);

    expect(screen.getByRole("status")).toHaveTextContent(
      "Your organization has reached its event allowance for other environments. Events are still accepted until Dec 27, 2026; after that, new events are refused until the month ends.",
    );
  });

  it("says until when events are refused at the hard limit", () => {
    render(<QuotaNoticeBanner notice={notice({ state: "hard", events: 1_100_000, graceEndsAt: "2026-12-20T00:00:00Z", refusedUntil: "2027-01-01T00:00:00Z" })} />);

    expect(screen.getByRole("status")).toHaveTextContent(
      "New events are refused until Jan 1, 2027: your organization stayed above its production event allowance after the grace period.",
    );
  });
});
