import { render } from "@solidjs/web";
import { fireEvent, getAllByTestId, getByTestId, queryByTestId } from "@testing-library/dom";
import { createSignal, flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  buildProfileUpdateRequest,
  ProfileFormFields,
  validateProfileDisplayName,
} from "./ProfileFormFields.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_PRESETS = [
  { name: "pronounPresets/01950000-0000-7000-8000-000000000001", displayName: "he/him" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000002", displayName: "she/her" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000003", displayName: "they/them" },
];

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("profile form helpers", () => {
  it("validates required display name", () => {
    expect(validateProfileDisplayName("Rowan")).toBeNull();
    expect(validateProfileDisplayName("   ")).toBe("Display name is required.");
  });

  it("builds trimmed ProfileUpdateRequest omitting blank optional fields", () => {
    expect(buildProfileUpdateRequest("  Rowan Vale ", "  she/they ", " Line 1\nLine 2  ")).toEqual({
      displayName: "Rowan Vale",
      pronouns: "she/they",
      background: "Line 1\nLine 2",
    });

    expect(buildProfileUpdateRequest("  Rowan Vale ", "   ", "  \n  ")).toEqual({
      displayName: "Rowan Vale",
    });
  });
});

describe("ProfileFormFields", () => {
  it("renders accessible inputs, updates values, toggles chip aria-pressed, and supports custom pronouns", () => {
    const container = document.createElement("div");
    document.body.appendChild(container);
    const dispose = render(() => {
      const [displayName, setDisplayName] = createSignal("Ada Lovelace");
      const [pronouns, setPronouns] = createSignal("");
      const [background, setBackground] = createSignal("");
      return (
        <ProfileFormFields
          idPrefix="test-profile"
          displayName={displayName()}
          onDisplayNameChange={setDisplayName}
          displayNameError={null}
          pronouns={pronouns()}
          onPronounsChange={setPronouns}
          pronounPresets={SAMPLE_PRESETS}
          background={background()}
          onBackgroundChange={setBackground}
        />
      );
    }, container);
    disposers.push(() => {
      dispose();
      container.remove();
    });

    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    expect(displayNameInput.value).toBe("Ada Lovelace");
    expect(displayNameInput.getAttribute("maxlength")).toBe("200");
    expect(displayNameInput.getAttribute("aria-invalid")).toBe("false");
    expect(queryByTestId(container, "profile-display-name-error")).toBeNull();

    fireEvent.input(displayNameInput, { target: { value: "Ada Byron" } });
    flush();
    expect(displayNameInput.value).toBe("Ada Byron");

    const chips = getAllByTestId(container, "pronoun-preset-chip");
    expect(chips).toHaveLength(3);
    expect(chips[1]?.getAttribute("aria-pressed")).toBe("false");

    fireEvent.click(chips[1] as HTMLButtonElement);
    flush();
    const pronounsInput = getByTestId(container, "profile-pronouns-input") as HTMLInputElement;
    expect(pronounsInput.value).toBe("she/her");
    expect(pronounsInput.getAttribute("maxlength")).toBe("100");
    expect(chips[1]?.getAttribute("aria-pressed")).toBe("true");
    expect(chips[0]?.getAttribute("aria-pressed")).toBe("false");

    fireEvent.input(pronounsInput, { target: { value: "fae/faer" } });
    flush();
    expect(pronounsInput.value).toBe("fae/faer");
    expect(chips[1]?.getAttribute("aria-pressed")).toBe("false");

    const backgroundInput = getByTestId(
      container,
      "profile-background-input",
    ) as HTMLTextAreaElement;
    expect(backgroundInput.getAttribute("maxlength")).toBe("2000");
    fireEvent.input(backgroundInput, { target: { value: "Line 1\nLine 2" } });
    flush();
    expect(backgroundInput.value).toBe("Line 1\nLine 2");
    expect(getByTestId(container, "profile-background-count").textContent).toContain(
      "13 / 2000 characters",
    );
  });

  it("renders inline display name error, loading presets indicator, and disabled controls", () => {
    const container = document.createElement("div");
    document.body.appendChild(container);
    const onChange = vi.fn();
    const dispose = render(
      () => (
        <ProfileFormFields
          idPrefix="disabled-profile"
          displayName=""
          onDisplayNameChange={onChange}
          displayNameError="Display name is required."
          pronouns=""
          onPronounsChange={onChange}
          pronounPresets={[]}
          presetsLoading={true}
          background=""
          onBackgroundChange={onChange}
          disabled={true}
        />
      ),
      container,
    );
    disposers.push(() => {
      dispose();
      container.remove();
    });

    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    expect(displayNameInput.disabled).toBe(true);
    expect(displayNameInput.getAttribute("aria-invalid")).toBe("true");
    expect(displayNameInput.getAttribute("aria-describedby")).toBe(
      "disabled-profile-display-name-error",
    );

    const errorEl = getByTestId(container, "profile-display-name-error");
    expect(errorEl.getAttribute("role")).toBe("alert");
    expect(errorEl.textContent).toBe("Display name is required.");

    expect(queryByTestId(container, "pronoun-preset-chips")).toBeNull();
    expect(getByTestId(container, "pronoun-presets-loading").textContent).toContain(
      "Loading pronoun suggestions",
    );
  });
});
