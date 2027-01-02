package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeAdminRequestPanelBrowserSupport {

  private static final By PANEL_LOCATOR =
      By.cssSelector("[data-testid='studio-admin-requests-panel']");
  private static final By FILTER_ALL_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='admin-requests-filter-all']");
  private static final By LOADING_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-requests-loading']");
  private static final By REQUEST_ITEM_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-item']");
  private static final By STATE_BADGE_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-state-badge']");
  private static final By DISPLAY_NAME_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-display-name']");
  private static final By ALIAS_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-alias']");
  private static final By REQUESTER_NAME_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-requester-name']");
  private static final By REQUESTER_EMAIL_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-requester-email']");
  private static final By DESCRIPTION_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-description']");
  private static final By NOTE_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-note']");
  private static final By APPROVED_ALIAS_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-approved-alias']");
  private static final By SHARED_REASON_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-shared-reason']");
  private static final By PRIVATE_BADGE_LOCATOR =
      By.cssSelector("[data-testid='private-admin-note-badge']");
  private static final By PRIVATE_REASON_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-private-reason']");
  private static final By DECIDED_BY_LOCATOR =
      By.cssSelector("[data-testid='admin-studio-request-decided-by']");
  private static final By APPROVE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='approve-studio-request-button']");
  private static final By OPEN_REJECT_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='open-reject-studio-request-button']");
  private static final By REJECT_FORM_LOCATOR =
      By.cssSelector("[data-testid='reject-studio-request-form']");
  private static final By REJECT_SHARED_INPUT_LOCATOR =
      By.cssSelector("[data-testid='reject-shared-reason-input']");
  private static final By REJECT_PRIVATE_INPUT_LOCATOR =
      By.cssSelector("[data-testid='reject-private-reason-input']");
  private static final By CONFIRM_REJECT_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='confirm-reject-studio-request-button']");

  private ComposeAdminRequestPanelBrowserSupport() {}

  static AdminRequestsPanelSnapshot awaitAndCapturePanel(RemoteWebDriver driver, Duration timeout) {
    awaitPanelReady(driver, timeout);
    return capturePanel(driver);
  }

  static AdminRequestsPanelSnapshot switchToAllRequestsAndCapture(
      RemoteWebDriver driver, Duration timeout) {
    awaitPanelReady(driver, timeout);
    driver.findElement(FILTER_ALL_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        "true"
                .equals(
                    currentDriver
                        .findElement(FILTER_ALL_BUTTON_LOCATOR)
                        .getDomAttribute("aria-pressed"))
            && currentDriver.findElements(LOADING_LOCATOR).isEmpty());
    return capturePanel(driver);
  }

  static AdminRequestsPanelSnapshot rejectRequestInUiAndInspectAll(
      RemoteWebDriver driver,
      String requestId,
      @Nullable String sharedReason,
      @Nullable String privateReason,
      Duration timeout) {
    checkArgument(!requestId.isBlank(), "requestId must not be blank");
    awaitPanelReady(driver, timeout);
    var itemLocator = itemByIdLocator(requestId);
    var targetItem = driver.findElement(itemLocator);
    targetItem.findElement(OPEN_REJECT_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElement(itemLocator).findElements(REJECT_FORM_LOCATOR).isEmpty());
    var form = driver.findElement(itemLocator).findElement(REJECT_FORM_LOCATOR);
    if (sharedReason != null) {
      replaceInputValue(form.findElement(REJECT_SHARED_INPUT_LOCATOR), sharedReason);
    }
    if (privateReason != null) {
      replaceInputValue(form.findElement(REJECT_PRIVATE_INPUT_LOCATOR), privateReason);
    }
    form.findElement(CONFIRM_REJECT_BUTTON_LOCATOR).click();
    wait.until(currentDriver ->
        currentDriver.findElements(LOADING_LOCATOR).isEmpty()
            && currentDriver.findElements(itemLocator).isEmpty());
    return switchToAllRequestsAndCapture(driver, timeout);
  }

  static AdminRequestsPanelSnapshot approveRequestInUiAndInspectAll(
      RemoteWebDriver driver, String requestId, Duration timeout) {
    checkArgument(!requestId.isBlank(), "requestId must not be blank");
    awaitPanelReady(driver, timeout);
    var itemLocator = itemByIdLocator(requestId);
    driver.findElement(itemLocator).findElement(APPROVE_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        currentDriver.findElements(LOADING_LOCATOR).isEmpty()
            && currentDriver.findElements(itemLocator).isEmpty());
    return switchToAllRequestsAndCapture(driver, timeout);
  }

  private static void awaitPanelReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(PANEL_LOCATOR).isEmpty()
            && currentDriver.findElements(LOADING_LOCATOR).isEmpty());
  }

  private static By itemByIdLocator(String requestId) {
    return By.cssSelector(
        "[data-testid='admin-studio-request-item'][data-request-id='" + requestId + "']");
  }

  private static AdminRequestsPanelSnapshot capturePanel(RemoteWebDriver driver) {
    var cards = ImmutableList.<RenderedAdminRequestCard>builder();
    for (WebElement item : driver.findElements(REQUEST_ITEM_LOCATOR)) {
      @Nullable String idAttr = item.getDomAttribute("data-request-id");
      cards.add(
          new RenderedAdminRequestCard(
              idAttr == null ? "" : idAttr,
              item.findElement(STATE_BADGE_LOCATOR).getText().trim(),
              item.findElement(DISPLAY_NAME_LOCATOR).getText().trim(),
              item.findElement(ALIAS_LOCATOR).getText().trim(),
              readOptionalChildText(item, REQUESTER_NAME_LOCATOR),
              readOptionalChildText(item, REQUESTER_EMAIL_LOCATOR),
              readOptionalChildText(item, DESCRIPTION_LOCATOR),
              readOptionalChildText(item, NOTE_LOCATOR),
              readOptionalChildText(item, APPROVED_ALIAS_LOCATOR),
              readOptionalChildText(item, SHARED_REASON_LOCATOR),
              !item.findElements(PRIVATE_BADGE_LOCATOR).isEmpty(),
              readOptionalChildText(item, PRIVATE_REASON_LOCATOR),
              readOptionalChildText(item, DECIDED_BY_LOCATOR),
              !item.findElements(APPROVE_BUTTON_LOCATOR).isEmpty(),
              !item.findElements(OPEN_REJECT_BUTTON_LOCATOR).isEmpty()));
    }
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new AdminRequestsPanelSnapshot(cards.build(), errors);
  }

  private static @Nullable String readOptionalChildText(WebElement parent, By locator) {
    var found = parent.findElements(locator);
    return found.isEmpty() ? null : found.getFirst().getText().trim();
  }

  private static void replaceInputValue(WebElement element, String newValue) {
    element.click();
    element.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
    if (!newValue.isEmpty()) {
      element.sendKeys(newValue);
    }
  }

  @Immutable
  record RenderedAdminRequestCard(
      String requestId,
      String state,
      String displayName,
      String alias,
      @Nullable String requesterName,
      @Nullable String requesterEmail,
      @Nullable String description,
      @Nullable String requestNote,
      @Nullable String approvedStudioAlias,
      @Nullable String sharedRejectionReason,
      boolean hasPrivateAdminNoteBadge,
      @Nullable String privateRejectionReason,
      @Nullable String decidedByText,
      boolean hasApproveButton,
      boolean hasRejectButton) {

    @Override
    public String toString() {
      return "RenderedAdminRequestCard[requestId="
          + requestId
          + ", state="
          + state
          + ", alias="
          + alias
          + ", privateRejectionReason=[REDACTED]]";
    }
  }

  @Immutable
  record AdminRequestsPanelSnapshot(
      ImmutableList<RenderedAdminRequestCard> requests,
      ImmutableList<String> severeConsoleErrors) {}
}
