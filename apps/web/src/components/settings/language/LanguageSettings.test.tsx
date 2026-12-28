import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LanguageSettings, reload } from "@/components/settings/language/LanguageSettings";
import { setBrowserLocale } from "@/lib/i18n/browser-locale";

const actions = vi.hoisted(() => ({ setLanguage: vi.fn() }));
vi.mock("@/lib/data/language-actions", () => actions);

describe("LanguageSettings", () => {
  beforeEach(() => {
    actions.setLanguage.mockReset();
    vi.spyOn(reload, "page").mockImplementation(() => {});
  });
  afterEach(() => {
    vi.restoreAllMocks();
    setBrowserLocale("en");
  });

  it("shows the current language and saves another one, then reloads the page", async () => {
    // GIVEN
    actions.setLanguage.mockResolvedValue({ ok: true });
    render(<LanguageSettings />);
    const select = screen.getByRole("combobox", { name: "Language" });
    expect(select).toHaveValue("en");
    expect(screen.getByRole("button", { name: "Save language" })).toBeDisabled();

    // WHEN
    await userEvent.selectOptions(select, "de");
    await userEvent.click(screen.getByRole("button", { name: "Save language" }));

    // THEN
    expect(actions.setLanguage).toHaveBeenCalledWith("de");
    await waitFor(() => expect(reload.page).toHaveBeenCalled());
    expect(screen.getByRole("option", { name: "Deutsch" })).toHaveAttribute("lang", "de");
  });

  it("says when the language could not be saved, and stays", async () => {
    actions.setLanguage.mockResolvedValue({ ok: false, error: "language.failed" });
    render(<LanguageSettings />);

    await userEvent.selectOptions(screen.getByRole("combobox", { name: "Language" }), "de");
    await userEvent.click(screen.getByRole("button", { name: "Save language" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("The language couldn't be saved. Try again.");
    expect(reload.page).not.toHaveBeenCalled();
  });

  it("is in German on a German page", () => {
    setBrowserLocale("de");
    render(<LanguageSettings />);

    expect(screen.getByRole("button", { name: "Sprache speichern" })).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "Sprache" })).toHaveValue("de");
  });
});
