package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeStudioBrowserSupport {

  private static final By INSTANCE_ADMIN_BADGE_LOCATOR =
      By.cssSelector("[data-testid='instance-admin-badge']");
  private static final By STUDIOS_SECTION_LOCATOR =
      By.cssSelector("[data-testid='studios-section']");
  private static final By REGISTRATION_STATUS_LOCATOR =
      By.cssSelector("[data-testid='studio-registration-status']");
  private static final By CREATE_STUDIO_TOGGLE_LOCATOR =
      By.cssSelector("[data-testid='create-studio-toggle']");
  private static final By CREATE_STUDIO_FORM_LOCATOR =
      By.cssSelector("[data-testid='create-studio-form']");
  private static final By DISPLAY_NAME_INPUT_LOCATOR =
      By.cssSelector("[data-testid='studio-display-name-input']");
  private static final By ALIAS_INPUT_LOCATOR =
      By.cssSelector("[data-testid='studio-alias-input']");
  private static final By DESCRIPTION_INPUT_LOCATOR =
      By.cssSelector("[data-testid='studio-description-input']");
  private static final By OWNER_EMAIL_INPUT_LOCATOR =
      By.cssSelector("[data-testid='studio-owner-email-input']");
  private static final By SUBMIT_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='submit-create-studio-button']");
  private static final By CREATE_SUCCESS_LOCATOR =
      By.cssSelector("[data-testid='create-studio-success']");
  private static final By STUDIOS_LOADING_LOCATOR =
      By.cssSelector("[data-testid='studios-loading']");
  private static final By STUDIOS_EMPTY_LOCATOR = By.cssSelector("[data-testid='studios-empty']");
  private static final By STUDIO_LIST_ITEM_LOCATOR =
      By.cssSelector("[data-testid='studio-list-item']");
  private static final By STUDIO_DISPLAY_NAME_LOCATOR =
      By.cssSelector("[data-testid='studio-display-name']");
  private static final By STUDIO_ALIAS_LOCATOR = By.cssSelector("[data-testid='studio-alias']");
  private static final By STUDIO_DESCRIPTION_LOCATOR =
      By.cssSelector("[data-testid='studio-description']");

  private ComposeStudioBrowserSupport() {}

  static WorkspaceStudiosSnapshot awaitAndCaptureWorkspaceStudios(
      RemoteWebDriver driver, Duration timeout) {
    awaitStudiosSectionReady(driver, timeout);
    return captureWorkspaceStudios(driver);
  }

  static WorkspaceStudiosSnapshot reloadWorkspaceAndCaptureStudios(
      RemoteWebDriver driver, Duration timeout) {
    driver.get(ComposeBrowserSupport.HAPROXY_INTERNAL_URL);
    ComposeAuthBrowserSupport.awaitSignedInViewReady(driver, timeout);
    awaitStudiosSectionReady(driver, timeout);
    return captureWorkspaceStudios(driver);
  }

  static StudioCreationBrowserOutcome openCreateFormAndSubmit(
      RemoteWebDriver driver,
      String displayName,
      @Nullable String customAlias,
      @Nullable String description,
      @Nullable String ownerEmail,
      Duration timeout) {
    awaitStudiosSectionReady(driver, timeout);
    driver.findElement(CREATE_STUDIO_TOGGLE_LOCATOR).click();
    awaitCreateFormOpen(driver, timeout);

    final var hadOwnerEmailInput = !driver.findElements(OWNER_EMAIL_INPUT_LOCATOR).isEmpty();
    replaceInputValue(driver.findElement(DISPLAY_NAME_INPUT_LOCATOR), displayName);
    final var derivedAlias = readInputValue(driver.findElement(ALIAS_INPUT_LOCATOR));
    if (customAlias != null) {
      replaceInputValue(driver.findElement(ALIAS_INPUT_LOCATOR), customAlias);
    }
    if (description != null) {
      replaceInputValue(driver.findElement(DESCRIPTION_INPUT_LOCATOR), description);
    }
    if (ownerEmail != null) {
      replaceInputValue(driver.findElement(OWNER_EMAIL_INPUT_LOCATOR), ownerEmail);
    }
    driver.findElement(SUBMIT_BUTTON_LOCATOR).click();
    awaitStudioCreationSettled(driver, timeout);

    var successNotice = driver.findElement(CREATE_SUCCESS_LOCATOR).getText().trim();
    var updatedWorkspace = captureWorkspaceStudios(driver);
    return new StudioCreationBrowserOutcome(
        derivedAlias, hadOwnerEmailInput, successNotice, updatedWorkspace);
  }

  private static void awaitStudiosSectionReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(STUDIOS_SECTION_LOCATOR).isEmpty()
            && currentDriver.findElements(STUDIOS_LOADING_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, REGISTRATION_STATUS_LOCATOR));
  }

  private static void awaitCreateFormOpen(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(CREATE_STUDIO_FORM_LOCATOR).isEmpty()
            && !currentDriver.findElements(DISPLAY_NAME_INPUT_LOCATOR).isEmpty()
            && !currentDriver.findElements(ALIAS_INPUT_LOCATOR).isEmpty());
  }

  private static void awaitStudioCreationSettled(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        currentDriver.findElements(CREATE_STUDIO_FORM_LOCATOR).isEmpty()
            && currentDriver.findElements(STUDIOS_LOADING_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, CREATE_SUCCESS_LOCATOR));
  }

  private static WorkspaceStudiosSnapshot captureWorkspaceStudios(RemoteWebDriver driver) {
    var hasBadge = !driver.findElements(INSTANCE_ADMIN_BADGE_LOCATOR).isEmpty();
    var badgeText =
        hasBadge ? driver.findElement(INSTANCE_ADMIN_BADGE_LOCATOR).getText().trim() : null;
    var registrationStatus = driver.findElement(REGISTRATION_STATUS_LOCATOR).getText().trim();
    var hasToggle = !driver.findElements(CREATE_STUDIO_TOGGLE_LOCATOR).isEmpty();
    var hasEmpty = !driver.findElements(STUDIOS_EMPTY_LOCATOR).isEmpty();
    var studios = readRenderedStudioCards(driver);
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new WorkspaceStudiosSnapshot(
        hasBadge, badgeText, registrationStatus, hasToggle, hasEmpty, studios, errors);
  }

  private static ImmutableList<RenderedStudioCard> readRenderedStudioCards(RemoteWebDriver driver) {
    var cards = ImmutableList.<RenderedStudioCard>builder();
    for (WebElement item : driver.findElements(STUDIO_LIST_ITEM_LOCATOR)) {
      var name = item.findElement(STUDIO_DISPLAY_NAME_LOCATOR).getText().trim();
      var alias = item.findElement(STUDIO_ALIAS_LOCATOR).getText().trim();
      var descElements = item.findElements(STUDIO_DESCRIPTION_LOCATOR);
      @Nullable String description =
          descElements.isEmpty() ? null : descElements.getFirst().getText();
      cards.add(new RenderedStudioCard(name, alias, description));
    }
    return cards.build();
  }

  private static boolean hasNonBlankText(WebDriver driver, By locator) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && !elements.getFirst().getText().trim().isEmpty();
  }

  private static String readInputValue(WebElement element) {
    @Nullable String value = element.getDomProperty("value");
    return value == null ? "" : value;
  }

  private static void replaceInputValue(WebElement element, String newValue) {
    element.click();
    element.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
    if (!newValue.isEmpty()) {
      element.sendKeys(newValue);
    }
  }

  @Immutable
  record RenderedStudioCard(String displayName, String alias, @Nullable String description) {}

  @Immutable
  record WorkspaceStudiosSnapshot(
      boolean hasInstanceAdminBadge,
      @Nullable String instanceAdminBadgeText,
      String registrationStatusText,
      boolean hasCreateStudioToggle,
      boolean hasStudiosEmpty,
      ImmutableList<RenderedStudioCard> studios,
      ImmutableList<String> severeConsoleErrors) {}

  @Immutable
  record StudioCreationBrowserOutcome(
      String derivedAlias,
      boolean hadOwnerEmailInput,
      String successNotice,
      WorkspaceStudiosSnapshot updatedWorkspace) {}
}
