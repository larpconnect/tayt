package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeStudioRequestBrowserSupport {

  private static final By REQUEST_SECTION_LOCATOR =
      By.cssSelector("[data-testid='studio-request-section']");
  private static final By POLICY_GUIDANCE_LOCATOR =
      By.cssSelector("[data-testid='studio-request-policy-guidance']");
  private static final By REQUEST_STUDIO_TOGGLE_LOCATOR =
      By.cssSelector("[data-testid='request-studio-toggle']");
  private static final By REQUEST_STUDIO_FORM_LOCATOR =
      By.cssSelector("[data-testid='request-studio-form']");
  private static final By DISPLAY_NAME_INPUT_LOCATOR =
      By.cssSelector("[data-testid='request-studio-display-name-input']");
  private static final By ALIAS_INPUT_LOCATOR =
      By.cssSelector("[data-testid='request-studio-alias-input']");
  private static final By DESCRIPTION_INPUT_LOCATOR =
      By.cssSelector("[data-testid='request-studio-description-input']");
  private static final By NOTE_INPUT_LOCATOR =
      By.cssSelector("[data-testid='request-studio-note-input']");
  private static final By SUBMIT_REQUEST_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='submit-request-studio-button']");
  private static final By REQUEST_SUCCESS_LOCATOR =
      By.cssSelector("[data-testid='create-studio-request-success']");
  private static final By REQUESTS_LOADING_LOCATOR =
      By.cssSelector("[data-testid='my-studio-requests-loading']");
  private static final By REQUEST_ITEM_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-item']");
  private static final By STATE_BADGE_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-state-badge']");
  private static final By ITEM_DISPLAY_NAME_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-display-name']");
  private static final By ITEM_ALIAS_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-alias']");
  private static final By ITEM_DESCRIPTION_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-description']");
  private static final By ITEM_NOTE_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-note']");
  private static final By ITEM_APPROVED_ALIAS_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-approved-alias']");
  private static final By ITEM_SHARED_REASON_LOCATOR =
      By.cssSelector("[data-testid='my-studio-request-shared-reason']");
  private static final By CANCEL_REQUEST_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='cancel-studio-request-button']");
  private static final By ADMIN_REQUESTS_PANEL_LOCATOR =
      By.cssSelector("[data-testid='studio-admin-requests-panel']");
  private static final By PRIVATE_NOTE_BADGE_LOCATOR =
      By.cssSelector("[data-testid='private-admin-note-badge']");
  private static final By ADMIN_PRIVATE_REASON_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-private-reason']");
  private static final By ADMIN_DECIDED_BY_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-decided-by']");

  private ComposeStudioRequestBrowserSupport() {}

  static RequesterWorkspaceSnapshot awaitAndCaptureRequesterWorkspace(
      RemoteWebDriver driver, Duration timeout) {
    var studiosWorkspace =
        ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(driver, timeout);
    awaitRequesterSectionReady(driver, timeout);
    return captureRequesterWorkspace(driver, studiosWorkspace);
  }

  static StudioRequestBrowserSubmission openRequestFormAndSubmit(
      RemoteWebDriver driver,
      String displayName,
      @Nullable String customAlias,
      @Nullable String description,
      @Nullable String requestNote,
      Duration timeout) {
    checkArgument(!displayName.isBlank(), "displayName must not be blank");
    awaitRequesterSectionReady(driver, timeout);
    driver.findElement(REQUEST_STUDIO_TOGGLE_LOCATOR).click();
    awaitRequestFormOpen(driver, timeout);
    replaceInputValue(driver.findElement(DISPLAY_NAME_INPUT_LOCATOR), displayName);
    final var derivedAlias = readInputValue(driver.findElement(ALIAS_INPUT_LOCATOR));
    if (customAlias != null) {
      replaceInputValue(driver.findElement(ALIAS_INPUT_LOCATOR), customAlias);
    }
    if (description != null) {
      replaceInputValue(driver.findElement(DESCRIPTION_INPUT_LOCATOR), description);
    }
    if (requestNote != null) {
      replaceInputValue(driver.findElement(NOTE_INPUT_LOCATOR), requestNote);
    }
    driver.findElement(SUBMIT_REQUEST_BUTTON_LOCATOR).click();
    awaitRequestSubmissionSettled(driver, timeout);
    var successNotice = driver.findElement(REQUEST_SUCCESS_LOCATOR).getText().trim();
    var updated = awaitAndCaptureRequesterWorkspace(driver, timeout);
    return new StudioRequestBrowserSubmission(derivedAlias, successNotice, updated);
  }

  private static void awaitRequesterSectionReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(REQUEST_SECTION_LOCATOR).isEmpty()
            && currentDriver.findElements(REQUESTS_LOADING_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, POLICY_GUIDANCE_LOCATOR));
  }

  private static void awaitRequestFormOpen(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(REQUEST_STUDIO_FORM_LOCATOR).isEmpty()
            && !currentDriver.findElements(DISPLAY_NAME_INPUT_LOCATOR).isEmpty()
            && !currentDriver.findElements(ALIAS_INPUT_LOCATOR).isEmpty());
  }

  private static void awaitRequestSubmissionSettled(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        currentDriver.findElements(REQUEST_STUDIO_FORM_LOCATOR).isEmpty()
            && currentDriver.findElements(REQUESTS_LOADING_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, REQUEST_SUCCESS_LOCATOR));
  }

  private static RequesterWorkspaceSnapshot captureRequesterWorkspace(
      RemoteWebDriver driver, ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot studios) {
    var guidance = driver.findElement(POLICY_GUIDANCE_LOCATOR).getText().trim();
    var hasRequestToggle = !driver.findElements(REQUEST_STUDIO_TOGGLE_LOCATOR).isEmpty();
    var hasAdminPanel = !driver.findElements(ADMIN_REQUESTS_PANEL_LOCATOR).isEmpty();
    var hasPrivateLeakElements =
        !driver.findElements(PRIVATE_NOTE_BADGE_LOCATOR).isEmpty()
            || !driver.findElements(ADMIN_PRIVATE_REASON_LOCATOR).isEmpty()
            || !driver.findElements(ADMIN_DECIDED_BY_LOCATOR).isEmpty();
    var items = readRequesterItems(driver);
    @Nullable String rawSource = driver.getPageSource();
    var pageSource = rawSource == null ? "" : rawSource;
    return new RequesterWorkspaceSnapshot(
        studios,
        guidance,
        hasRequestToggle,
        hasAdminPanel,
        hasPrivateLeakElements,
        items,
        pageSource);
  }

  private static ImmutableList<RenderedRequesterRequestCard> readRequesterItems(
      RemoteWebDriver driver) {
    var cards = ImmutableList.<RenderedRequesterRequestCard>builder();
    for (WebElement item : driver.findElements(REQUEST_ITEM_LOCATOR)) {
      @Nullable String requestIdAttr = item.getDomAttribute("data-request-id");
      var requestId = requestIdAttr == null ? "" : requestIdAttr;
      var state = item.findElement(STATE_BADGE_LOCATOR).getText().trim();
      var displayName = item.findElement(ITEM_DISPLAY_NAME_LOCATOR).getText().trim();
      var alias = item.findElement(ITEM_ALIAS_LOCATOR).getText().trim();
      var description = readOptionalChildText(item, ITEM_DESCRIPTION_LOCATOR);
      var note = readOptionalChildText(item, ITEM_NOTE_LOCATOR);
      var approvedAlias = readOptionalChildText(item, ITEM_APPROVED_ALIAS_LOCATOR);
      var sharedReason = readOptionalChildText(item, ITEM_SHARED_REASON_LOCATOR);
      var hasCancel = !item.findElements(CANCEL_REQUEST_BUTTON_LOCATOR).isEmpty();
      cards.add(
          new RenderedRequesterRequestCard(
              requestId,
              state,
              displayName,
              alias,
              description,
              note,
              approvedAlias,
              sharedReason,
              hasCancel));
    }
    return cards.build();
  }

  private static @Nullable String readOptionalChildText(WebElement parent, By locator) {
    var found = parent.findElements(locator);
    return found.isEmpty() ? null : found.getFirst().getText().trim();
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
  record RenderedRequesterRequestCard(
      String requestId,
      String state,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String requestNote,
      @Nullable String approvedStudioAlias,
      @Nullable String sharedRejectionReason,
      boolean hasCancelButton) {}

  @Immutable
  record RequesterWorkspaceSnapshot(
      ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot studiosWorkspace,
      String policyGuidanceText,
      boolean hasRequestStudioToggle,
      boolean hasAdminRequestsPanel,
      boolean hasAdminModerationDomElements,
      ImmutableList<RenderedRequesterRequestCard> requests,
      String pageSource) {}

  @Immutable
  record StudioRequestBrowserSubmission(
      String derivedAlias, String successNotice, RequesterWorkspaceSnapshot updatedWorkspace) {}
}
