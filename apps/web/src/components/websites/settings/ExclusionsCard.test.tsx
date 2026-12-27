import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ExclusionsCard } from "@/components/websites/settings/ExclusionsCard";

const actions = vi.hoisted(() => ({ updateExclusions: vi.fn() }));
vi.mock("@/lib/data/exclusion-actions", () => actions);

const paths = () => screen.getByLabelText("Excluded pages");
const ranges = () => screen.getByLabelText("Excluded IP addresses");
const save = () => screen.getByRole("button", { name: "Save exclusions" });

describe("ExclusionsCard", () => {
  beforeEach(() => actions.updateExclusions.mockReset());

  it("shows the stored lists one entry per line and saves nothing until something changes", () => {
    // WHEN
    render(<ExclusionsCard siteId="site-1" paths={["/admin/**", "/preview/*"]} ranges={["10.0.0.0/8"]} />);

    // THEN
    expect(paths()).toHaveValue("/admin/**\n/preview/*");
    expect(ranges()).toHaveValue("10.0.0.0/8");
    expect(save()).toBeDisabled();
  });

  it("sends only the changed list, without empty lines, and shows what was stored", async () => {
    // GIVEN
    actions.updateExclusions.mockResolvedValue({ ok: true, paths: ["/admin/**"], ranges: ["10.0.0.0/8", "192.0.2.7/32"] });
    render(<ExclusionsCard siteId="site-1" paths={["/admin/**"]} ranges={["10.0.0.0/8"]} />);

    // WHEN
    await userEvent.type(ranges(), "\n\n  192.0.2.7  ");
    await userEvent.click(save());

    // THEN
    expect(actions.updateExclusions).toHaveBeenCalledWith(
      "site-1",
      { excluded_ip_ranges: ["10.0.0.0/8", "192.0.2.7"] },
      expect.any(String),
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Exclusions saved.");
    expect(ranges()).toHaveValue("10.0.0.0/8\n192.0.2.7/32");
    expect(save()).toBeDisabled();
  });

  it("clears a list", async () => {
    // GIVEN
    actions.updateExclusions.mockResolvedValue({ ok: true, paths: [], ranges: ["10.0.0.0/8"] });
    render(<ExclusionsCard siteId="site-1" paths={["/admin"]} ranges={["10.0.0.0/8"]} />);

    // WHEN
    await userEvent.clear(paths());
    await userEvent.click(save());

    // THEN
    expect(actions.updateExclusions).toHaveBeenCalledWith("site-1", { excluded_paths: [] }, expect.any(String));
  });

  it("points at paths that do not start with / before sending", async () => {
    // GIVEN
    render(<ExclusionsCard siteId="site-1" paths={[]} ranges={[]} />);

    // WHEN
    await userEvent.type(paths(), "/ok\nadmin\n/fine\npreview");
    await userEvent.click(save());

    // THEN
    expect(actions.updateExclusions).not.toHaveBeenCalled();
    expect(paths()).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByText(/Check these lines: 2, 4\./)).toBeInTheDocument();
  });

  it("refuses more than 50 entries before sending", async () => {
    // GIVEN
    render(<ExclusionsCard siteId="site-1" paths={[]} ranges={Array.from({ length: 50 }, (_, i) => `10.0.${i}.0/24`)} />);

    // WHEN
    await userEvent.type(ranges(), "\n10.1.0.0/16");
    await userEvent.click(save());

    // THEN
    expect(actions.updateExclusions).not.toHaveBeenCalled();
    expect(screen.getByText("Enter at most 50 entries.")).toBeInTheDocument();
  });

  it("points at the lines the API refused, counting the lines as typed", async () => {
    // GIVEN the API refuses the second entry, which is on line 3
    actions.updateExclusions.mockResolvedValue({ ok: false, invalid: { paths: [], ranges: [1] }, keepKey: false });
    render(<ExclusionsCard siteId="site-1" paths={[]} ranges={[]} />);

    // WHEN
    await userEvent.type(ranges(), "10.0.0.0/8\n\noffice");
    await userEvent.click(save());

    // THEN
    expect(await screen.findByText(/Check these lines: 3\./)).toBeInTheDocument();
    expect(ranges()).toHaveAttribute("aria-invalid", "true");
  });

  it("explains a refusal of the whole change", async () => {
    // GIVEN
    actions.updateExclusions.mockResolvedValue({
      ok: false,
      invalid: { paths: [], ranges: [] },
      error: "siteSettings.forbidden",
      keepKey: false,
    });
    render(<ExclusionsCard siteId="site-1" paths={[]} ranges={[]} />);

    // WHEN
    await userEvent.type(paths(), "/admin");
    await userEvent.click(save());

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("Your role does not allow this change.");
  });
});
