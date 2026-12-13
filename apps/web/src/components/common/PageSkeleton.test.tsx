import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { PageSkeleton } from "@/components/common/PageSkeleton";

describe("PageSkeleton", () => {
  it("announces a single loading status to screen readers", () => {
    render(<PageSkeleton />);

    expect(screen.getByRole("status")).toHaveTextContent("Loading…");
  });

  it("hides the decorative placeholder shapes from assistive technology", () => {
    const { container } = render(<PageSkeleton stats={3} />);

    const shapes = container.querySelectorAll('[data-slot="skeleton"]');
    expect(shapes.length).toBeGreaterThan(0);
    shapes.forEach((shape) => expect(shape.closest('[aria-hidden="true"]')).not.toBeNull());
  });

  it("renders the requested number of stat cards", () => {
    const { container } = render(<PageSkeleton stats={4} />);

    // Each stat card has one round icon placeholder.
    expect(container.querySelectorAll('[data-slot="skeleton"].rounded-full')).toHaveLength(4);
  });

  it("does not pulse for people who prefer reduced motion", () => {
    const { container } = render(<PageSkeleton />);

    container
      .querySelectorAll('[data-slot="skeleton"]')
      .forEach((shape) => expect(shape).toHaveClass("motion-reduce:animate-none"));
  });
});
