import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { GeneralCard } from "@/components/websites/settings/GeneralCard";
import { HostnamesCard } from "@/components/websites/settings/HostnamesCard";
import { TrackingKeyCard } from "@/components/websites/settings/TrackingKeyCard";

const actions = vi.hoisted(() => ({
  updateWebsite: vi.fn(),
  addAllowedHostname: vi.fn(),
  removeAllowedHostname: vi.fn(),
  rotateTrackingKey: vi.fn(),
  addEnvironment: vi.fn(),
  deleteEnvironment: vi.fn(),
}));
vi.mock("@/lib/data/site-settings-actions", () => actions);

beforeEach(() => {
  for (const action of Object.values(actions)) action.mockReset().mockResolvedValue({ ok: true });
});

describe("GeneralCard", () => {
  it("sends only the changed timezone, after warning about the day of the change", async () => {
    // GIVEN
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);
    expect(screen.getByRole("button", { name: "Save changes" })).toBeDisabled();

    // WHEN
    await userEvent.selectOptions(screen.getByLabelText("Timezone"), "Europe/Lisbon");

    // THEN
    expect(screen.getByLabelText("Timezone")).toHaveAccessibleDescription(
      expect.stringContaining("The new timezone applies to events from now on."),
    );
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(actions.updateWebsite).toHaveBeenCalledWith("site-1", { timezone: "Europe/Lisbon" }, expect.stringMatching(/^[0-9a-f-]{36}$/));
    expect(await screen.findByRole("status")).toHaveTextContent("Changes saved.");
  });

  it("sends only the changed reporting currency, and shows the API's refusal of it at the select", async () => {
    // GIVEN
    actions.updateWebsite.mockResolvedValueOnce({
      ok: false,
      fieldErrors: { reportingCurrency: "siteSettings.reportingCurrencyInvalid" },
      keepKey: false,
    });
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);
    expect(screen.getByLabelText("Reporting currency")).toHaveDisplayValue("EUR – Euro");

    // WHEN
    await userEvent.selectOptions(screen.getByLabelText("Reporting currency"), "USD");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));

    // THEN
    expect(actions.updateWebsite).toHaveBeenCalledWith("site-1", { reporting_currency: "USD" }, expect.stringMatching(/^[0-9a-f-]{36}$/));
    await vi.waitFor(() =>
      expect(screen.getByLabelText("Reporting currency")).toHaveAccessibleDescription(
        expect.stringContaining("Choose a currency from the list."),
      ),
    );
    expect(screen.getByLabelText("Reporting currency")).toHaveAccessibleDescription(
      expect.stringContaining("A change applies to past reports too."),
    );
  });

  it("sends only the changed personal-data guard", async () => {
    // GIVEN
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);
    const guard = screen.getByLabelText("Personal data in event properties");
    expect(guard).toHaveDisplayValue("Store the event and warn");
    expect(guard).toHaveAccessibleDescription(expect.stringContaining("without the value"));

    // WHEN
    await userEvent.selectOptions(guard, "block");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));

    // THEN
    expect(actions.updateWebsite).toHaveBeenCalledWith("site-1", { personal_data_guard: "block" }, expect.stringMatching(/^[0-9a-f-]{36}$/));
    expect(await screen.findByRole("status")).toHaveTextContent("Changes saved.");
  });

  it("refuses an empty name without calling the API", async () => {
    // GIVEN
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);

    // WHEN
    await userEvent.clear(screen.getByLabelText("Name"));
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));

    // THEN
    expect(screen.getByLabelText("Name")).toHaveAccessibleDescription("Enter a name of up to 100 characters.");
    expect(actions.updateWebsite).not.toHaveBeenCalled();
  });

  it("retries with the same key after a failure the API did not store", async () => {
    // GIVEN
    actions.updateWebsite.mockResolvedValueOnce({ ok: false, fieldErrors: {}, error: "siteSettings.saveFailed", keepKey: true });
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);
    await userEvent.type(screen.getByLabelText("Name"), " EU");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("The changes could not be saved.");

    // WHEN
    await userEvent.click(await screen.findByRole("button", { name: "Save changes" }));

    // THEN
    await vi.waitFor(() => expect(actions.updateWebsite).toHaveBeenCalledTimes(2));
    const [first, retry] = actions.updateWebsite.mock.calls.map(([, , key]) => key);
    expect(retry).toBe(first);
  });

  it("shows the API's refusal and sends the next attempt with a new key", async () => {
    // GIVEN: the API stores a 4xx answer with the key and would replay it
    actions.updateWebsite.mockResolvedValueOnce({ ok: false, fieldErrors: {}, error: "siteSettings.forbidden", keepKey: false });
    render(<GeneralCard siteId="site-1" name="Shop" timezone="Europe/Berlin" reportingCurrency="EUR" personalDataGuard="warn" />);
    await userEvent.type(screen.getByLabelText("Name"), " EU");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Your role does not allow this change.");

    // WHEN
    await userEvent.click(await screen.findByRole("button", { name: "Save changes" }));

    // THEN
    await vi.waitFor(() => expect(actions.updateWebsite).toHaveBeenCalledTimes(2));
    const [first, retry] = actions.updateWebsite.mock.calls.map(([, , key]) => key);
    expect(retry).not.toBe(first);
  });
});

describe("HostnamesCard", () => {
  it("adds a pasted address as its hostname", async () => {
    // GIVEN
    render(<HostnamesCard siteId="site-1" hostnames={["shop.example.com"]} />);

    // WHEN
    await userEvent.type(screen.getByLabelText("Add a domain"), "https://WWW.Shop.Example.com/cart");
    await userEvent.click(screen.getByRole("button", { name: "Add domain" }));

    // THEN
    expect(actions.addAllowedHostname).toHaveBeenCalledWith("site-1", "www.shop.example.com", expect.any(String));
    await vi.waitFor(() => expect(screen.getByLabelText("Add a domain")).toHaveValue(""));
  });

  it("refuses a domain the website already allows", async () => {
    // GIVEN
    render(<HostnamesCard siteId="site-1" hostnames={["shop.example.com"]} />);

    // WHEN
    await userEvent.type(screen.getByLabelText("Add a domain"), "shop.example.com");
    await userEvent.click(screen.getByRole("button", { name: "Add domain" }));

    // THEN
    expect(screen.getByLabelText("Add a domain")).toHaveAccessibleDescription("This website already allows this domain.");
    expect(actions.addAllowedHostname).not.toHaveBeenCalled();
  });

  it("keeps the last domain and removes one of several", async () => {
    // GIVEN
    const { rerender } = render(<HostnamesCard siteId="site-1" hostnames={["shop.example.com"]} />);
    expect(screen.getByRole("button", { name: "Remove shop.example.com" })).toBeDisabled();
    rerender(<HostnamesCard siteId="site-1" hostnames={["shop.example.com", "www.shop.example.com"]} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Remove www.shop.example.com" }));

    // THEN
    expect(actions.removeAllowedHostname).toHaveBeenCalledWith("site-1", "www.shop.example.com", expect.any(String));
  });
});

describe("TrackingKeyCard", () => {
  const trackingKey = {
    environment: "production",
    key: "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd",
    created_at: "2026-12-13T09:30:00Z",
    previous_key: { key: "om_pk_OldKey1234567890ab", expires_at: "2026-12-14T09:30:00Z" },
  };

  it("shows the key and the previous key while it still works", () => {
    render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey]} canManage />);

    expect(screen.getByText("om_pk_7Hq2Lx9RtV4mNc8Ws3Jd")).toBeInTheDocument();
    expect(screen.getByText(/The previous key om_pk_OldKey1234567890ab works until/)).toBeInTheDocument();
  });

  it("shows other members the key to copy, without rotating it or adding environments", () => {
    render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey]} canManage={false} />);

    expect(screen.getByText("om_pk_7Hq2Lx9RtV4mNc8Ws3Jd")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Rotate key" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add environment" })).not.toBeInTheDocument();
  });

  it("rotates after confirmation, keeping the old key for 24 hours unless told to stop it", async () => {
    // GIVEN
    render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey]} canManage />);
    await userEvent.click(screen.getByRole("button", { name: "Rotate key" }));
    const dialog = await screen.findByRole("dialog", { name: "Replace the tracking key?" });
    expect(within(dialog).getByRole("radio", { name: /Keep the old key working for 24 hours/ })).toBeChecked();

    // WHEN
    await userEvent.click(within(dialog).getByRole("radio", { name: /Stop the old key at once/ }));
    await userEvent.click(within(dialog).getByRole("button", { name: "Replace key" }));

    // THEN
    expect(actions.rotateTrackingKey).toHaveBeenCalledWith("site-1", "production", 0, expect.any(String));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  async function openAddEnvironment(keys = [trackingKey]) {
    render(<TrackingKeyCard siteId="site-1" trackingKeys={keys} canManage />);
    await userEvent.click(screen.getByRole("button", { name: "Add environment" }));
    return screen.findByRole("dialog", { name: "Add an environment" });
  }

  it("adds an environment and closes the dialog", async () => {
    // GIVEN
    const dialog = await openAddEnvironment();

    // WHEN
    await userEvent.type(within(dialog).getByLabelText("Name"), "staging");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add environment" }));

    // THEN
    expect(actions.addEnvironment).toHaveBeenCalledWith("site-1", "staging", expect.stringMatching(/^[0-9a-f-]{36}$/));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it.each([
    ["an invalid name", [trackingKey], "Staging", /Use lowercase letters/],
    ["a name the site has", [trackingKey], "production", /already has this environment/],
    [
      "an eleventh environment",
      Array.from({ length: 10 }, (_, i) => ({ ...trackingKey, environment: i ? `env${i}` : "production" })),
      "staging",
      /the most it can have \(10\)/,
    ],
  ])("refuses %s without calling the API", async (_case, keys, name, message) => {
    // GIVEN
    const dialog = await openAddEnvironment(keys);

    // WHEN
    await userEvent.type(within(dialog).getByLabelText("Name"), name);
    await userEvent.click(within(dialog).getByRole("button", { name: "Add environment" }));

    // THEN
    expect(within(dialog).getByLabelText("Name")).toHaveAccessibleDescription(message);
    expect(within(dialog).getByLabelText("Name")).toHaveAttribute("aria-invalid", "true");
    expect(actions.addEnvironment).not.toHaveBeenCalled();
  });

  it("shows the API's refusal in the dialog and keeps it open", async () => {
    // GIVEN
    actions.addEnvironment.mockResolvedValueOnce({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.forbidden",
      keepKey: false,
    });
    const dialog = await openAddEnvironment();

    // WHEN
    await userEvent.type(within(dialog).getByLabelText("Name"), "staging");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add environment" }));

    // THEN
    await vi.waitFor(() =>
      expect(within(dialog).getByLabelText("Name")).toHaveAccessibleDescription(/Your role does not allow this change/),
    );
    expect(screen.getByRole("dialog", { name: "Add an environment" })).toBeInTheDocument();
  });

  it("deletes an environment other than production after asking, and offers no deletion for production", async () => {
    // GIVEN
    const staging = { ...trackingKey, environment: "staging", previous_key: null };
    render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey, staging]} canManage />);
    expect(screen.queryByRole("button", { name: "Delete environment: production" })).not.toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete environment: staging" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete the staging environment?" });
    expect(dialog).toHaveAccessibleDescription(/deleted within 7 days/);
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete environment" }));

    // THEN
    expect(actions.deleteEnvironment).toHaveBeenCalledWith("site-1", "staging", expect.stringMatching(/^[0-9a-f-]{36}$/));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it("keeps the deletion dialog open with the API's refusal, and offers no deletion without the right role", async () => {
    // GIVEN
    actions.deleteEnvironment.mockResolvedValueOnce({ ok: false, fieldErrors: {}, error: undefined, keepKey: false });
    const staging = { ...trackingKey, environment: "staging", previous_key: null };
    const { unmount } = render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey, staging]} canManage />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete environment: staging" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete the staging environment?" });
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete environment" }));

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("The environment could not be deleted.");
    unmount();
    render(<TrackingKeyCard siteId="site-1" trackingKeys={[trackingKey, staging]} canManage={false} />);
    expect(screen.queryByRole("button", { name: "Delete environment: staging" })).not.toBeInTheDocument();
  });
});
