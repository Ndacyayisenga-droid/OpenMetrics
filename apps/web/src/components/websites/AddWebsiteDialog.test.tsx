import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AddWebsiteDialog } from "@/components/websites/AddWebsiteDialog";
import { normalise } from "@/components/websites/fields";
import { Button } from "@/components/ui/button";

const actions = vi.hoisted(() => ({ addWebsite: vi.fn(), removeWebsite: vi.fn() }));
vi.mock("@/lib/data/site-actions", () => actions);

// Lets a test make the URL update never finish, as a slow server refresh does with `shallow: false`.
const url = vi.hoisted(() => ({ neverSettles: false }));
vi.mock("nuqs", async (importOriginal) => {
  const actual = await importOriginal<typeof import("nuqs")>();
  return {
    ...actual,
    useQueryState: ((...args: Parameters<typeof actual.useQueryState>) => {
      const [value, setValue] = actual.useQueryState(...args);
      return [value, url.neverSettles ? () => new Promise(() => {}) : setValue];
    }) as typeof actual.useQueryState,
  };
});

function renderDialog(onUrlUpdate?: OnUrlUpdateFunction) {
  render(
    <NuqsTestingAdapter onUrlUpdate={onUrlUpdate}>
      <AddWebsiteDialog existing={["taken.example.com"]} trigger={<Button>Open</Button>} />
    </NuqsTestingAdapter>,
  );
}

async function fillAndSubmit(domain: string, name?: string) {
  await userEvent.click(screen.getByRole("button", { name: "Open" }));
  await userEvent.type(await screen.findByLabelText("Domain"), domain);
  if (name) await userEvent.type(screen.getByLabelText("Name"), name);
  await userEvent.click(screen.getByRole("button", { name: "Add Website" }));
}

describe("AddWebsiteDialog", () => {
  beforeEach(() => {
    actions.addWebsite.mockReset();
    url.neverSettles = false;
  });

  it("normalises a pasted address to its hostname", () => {
    expect(normalise("  HTTPS://Shop.Example.com/path?x=1 ")).toBe("shop.example.com");
    expect(normalise("example.com.")).toBe("example.com");
  });

  it("creates the site with the domain as its name and the browser's timezone, then selects it", async () => {
    // GIVEN
    actions.addWebsite.mockResolvedValue({ ok: true, siteId: "new-site" });
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderDialog(onUrlUpdate);

    // WHEN
    await fillAndSubmit("https://Shop.Example.com/");

    // THEN
    expect(actions.addWebsite).toHaveBeenCalledWith({
      name: "shop.example.com",
      hostname: "shop.example.com",
      timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      idempotencyKey: expect.stringMatching(/^[0-9a-f-]{36}$/),
    });
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("site")).toBe("new-site");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("opens again at once after adding, while the page's data still reloads", async () => {
    // GIVEN a URL update that has not finished (a slow server refresh)
    actions.addWebsite.mockResolvedValue({ ok: true, siteId: "new-site" });
    url.neverSettles = true;
    renderDialog();
    await fillAndSubmit("shop.example.com");
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Open" }));

    // THEN
    expect(await screen.findByRole("dialog", { name: "Add a website" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Add Website" })).toBeEnabled();
  });

  it("starts again empty, in the browser's timezone, after cancelling", async () => {
    // GIVEN
    renderDialog();
    await userEvent.click(screen.getByRole("button", { name: "Open" }));
    await userEvent.type(await screen.findByLabelText("Domain"), "shop.example.com");
    await userEvent.selectOptions(screen.getByLabelText("Timezone"), "Pacific/Auckland");

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Cancel" }));
    await userEvent.click(screen.getByRole("button", { name: "Open" }));

    // THEN
    expect(await screen.findByLabelText("Domain")).toHaveValue("");
    expect(screen.getByLabelText("Timezone")).toHaveValue(Intl.DateTimeFormat().resolvedOptions().timeZone);
  });

  it("checks the domain before sending it", async () => {
    // GIVEN
    renderDialog();

    // WHEN
    await fillAndSubmit("not a domain");

    // THEN
    expect(screen.getByLabelText("Domain")).toHaveAccessibleDescription("Enter a valid domain, like example.com.");
    expect(actions.addWebsite).not.toHaveBeenCalled();
  });

  it("refuses a domain the organization already uses", async () => {
    // GIVEN
    renderDialog();

    // WHEN
    await fillAndSubmit("taken.example.com");

    // THEN
    expect(screen.getByText("Another website of your organization already uses this domain.")).toBeInTheDocument();
    expect(actions.addWebsite).not.toHaveBeenCalled();
  });

  it("shows the API's field errors and sends a retry of the same input with the same key", async () => {
    // GIVEN
    actions.addWebsite.mockResolvedValueOnce({ ok: false, fieldErrors: {}, error: "websitesPage.addFailed", keepKey: true });
    actions.addWebsite.mockResolvedValueOnce({ ok: false, fieldErrors: { hostname: "websitesPage.domainExists" }, keepKey: false });
    renderDialog();
    await fillAndSubmit("shop.example.com", "Shop");
    expect(await screen.findByRole("alert")).toHaveTextContent("The website could not be added. Try again in a moment.");

    // WHEN
    await userEvent.click(await screen.findByRole("button", { name: "Add Website" }));

    // THEN
    expect(await screen.findByText("Another website of your organization already uses this domain.")).toBeInTheDocument();
    const [first, retry] = actions.addWebsite.mock.calls.map(([input]) => input.idempotencyKey);
    expect(retry).toBe(first);
  });

  it("sends the same input with a new key after an answer the API stored", async () => {
    // GIVEN
    actions.addWebsite.mockResolvedValue({ ok: false, fieldErrors: {}, error: "websitesPage.addForbidden", keepKey: false });
    renderDialog();
    await fillAndSubmit("shop.example.com");
    await screen.findByRole("alert");

    // WHEN
    await userEvent.click(await screen.findByRole("button", { name: "Add Website" }));

    // THEN
    await vi.waitFor(() => expect(actions.addWebsite).toHaveBeenCalledTimes(2));
    const [first, retry] = actions.addWebsite.mock.calls.map(([input]) => input.idempotencyKey);
    expect(retry).not.toBe(first);
  });

  it("sends changed input with a new key", async () => {
    // GIVEN
    actions.addWebsite.mockResolvedValue({ ok: false, fieldErrors: {}, error: "websitesPage.addFailed", keepKey: true });
    renderDialog();
    await fillAndSubmit("shop.example.com");
    await screen.findByRole("alert");

    // WHEN
    await userEvent.type(screen.getByLabelText("Name"), "Shop");
    await userEvent.click(await screen.findByRole("button", { name: "Add Website" }));

    // THEN
    await vi.waitFor(() => expect(actions.addWebsite).toHaveBeenCalledTimes(2));
    const [first, changed] = actions.addWebsite.mock.calls.map(([input]) => input.idempotencyKey);
    expect(changed).not.toBe(first);
  });
});
