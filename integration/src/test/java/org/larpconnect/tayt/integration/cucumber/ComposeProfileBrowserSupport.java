package org.larpconnect.tayt.integration.cucumber;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeProfileBrowserSupport {

  private static final By PRONOUNS_INPUT_LOCATOR =
      By.cssSelector("[data-testid='profile-pronouns-input']");
  private static final By BACKGROUND_INPUT_LOCATOR =
      By.cssSelector("[data-testid='profile-background-input']");
  private static final By COMPLETE_ONBOARDING_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='complete-onboarding-button']");
  private static final By EDIT_PROFILE_FORM_LOCATOR =
      By.cssSelector("[data-testid='edit-profile-form']");
  private static final By SAVE_PROFILE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='save-profile-button']");
  private static final By PRONOUN_PRESETS_LOADING_LOCATOR =
      By.cssSelector("[data-testid='pronoun-presets-loading']");

  private ComposeProfileBrowserSupport() {}

  static ComposeAuthBrowserSupport.SignedInViewSnapshot completeOnboarding(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session,
      @Nullable String overrideDisplayName,
      @Nullable String pronounChipLabel,
      @Nullable String customPronouns,
      @Nullable String background,
      Duration timeout) {
    var driver = session.driver();
    if (overrideDisplayName != null) {
      replaceInputValue(
          driver.findElement(ComposeAuthBrowserSupport.DISPLAY_NAME_INPUT_LOCATOR),
          overrideDisplayName);
    }
    applyPronounsInput(driver, pronounChipLabel, customPronouns);
    if (background != null) {
      replaceInputValue(driver.findElement(BACKGROUND_INPUT_LOCATOR), background);
    }
    driver.findElement(COMPLETE_ONBOARDING_BUTTON_LOCATOR).click();
    ComposeAuthBrowserSupport.awaitSignedInViewReady(driver, timeout);
    return ComposeAuthBrowserSupport.captureSignedInView(driver);
  }

  static ComposeAuthBrowserSupport.SignedInViewSnapshot editWorkspaceProfile(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session,
      String newDisplayName,
      @Nullable String newPronouns,
      @Nullable String newBackground,
      Duration timeout) {
    var driver = session.driver();
    driver.findElement(ComposeAuthBrowserSupport.EDIT_PROFILE_BUTTON_LOCATOR).click();
    awaitEditProfileFormReady(driver, timeout);
    replaceInputValue(
        driver.findElement(ComposeAuthBrowserSupport.DISPLAY_NAME_INPUT_LOCATOR), newDisplayName);
    replaceInputValue(
        driver.findElement(PRONOUNS_INPUT_LOCATOR), newPronouns == null ? "" : newPronouns);
    replaceInputValue(
        driver.findElement(BACKGROUND_INPUT_LOCATOR), newBackground == null ? "" : newBackground);
    driver.findElement(SAVE_PROFILE_BUTTON_LOCATOR).click();
    awaitEditProfileFormClosed(driver, timeout);
    ComposeAuthBrowserSupport.awaitSignedInViewReady(driver, timeout);
    return ComposeAuthBrowserSupport.captureSignedInView(driver);
  }

  private static void applyPronounsInput(
      RemoteWebDriver driver, @Nullable String pronounChipLabel, @Nullable String customPronouns) {
    if (pronounChipLabel != null) {
      var chip = findPronounChip(driver, pronounChipLabel);
      chip.click();
      var pressed = chip.getDomAttribute("aria-pressed");
      if (!"true".equals(pressed)) {
        throw new AssertionError(
            "Expected pronoun chip '" + pronounChipLabel + "' to have aria-pressed='true'");
      }
      @Nullable String inputValue =
          driver.findElement(PRONOUNS_INPUT_LOCATOR).getDomProperty("value");
      if (!pronounChipLabel.equals(inputValue)) {
        throw new AssertionError(
            "Expected pronouns input to match clicked chip '"
                + pronounChipLabel
                + "' but got '"
                + inputValue
                + "'");
      }
      return;
    }
    if (customPronouns != null) {
      replaceInputValue(driver.findElement(PRONOUNS_INPUT_LOCATOR), customPronouns);
    }
  }

  private static WebElement findPronounChip(RemoteWebDriver driver, String expectedLabel) {
    for (WebElement chip :
        driver.findElements(ComposeAuthBrowserSupport.PRONOUN_PRESET_CHIP_LOCATOR)) {
      if (expectedLabel.equals(chip.getText().trim())) {
        return chip;
      }
    }
    throw new AssertionError("Pronoun quick-pick chip not found: " + expectedLabel);
  }

  private static void awaitEditProfileFormReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(EDIT_PROFILE_FORM_LOCATOR).isEmpty()
            && currentDriver.findElements(PRONOUN_PRESETS_LOADING_LOCATOR).isEmpty()
            && !currentDriver.findElements(SAVE_PROFILE_BUTTON_LOCATOR).isEmpty());
  }

  private static void awaitEditProfileFormClosed(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> currentDriver.findElements(EDIT_PROFILE_FORM_LOCATOR).isEmpty());
  }

  private static void replaceInputValue(WebElement element, String newValue) {
    element.click();
    element.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
    if (!newValue.isEmpty()) {
      element.sendKeys(newValue);
    }
  }
}
