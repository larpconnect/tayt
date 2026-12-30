package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeAdminInvitePanelBrowserSupport {

  static final By INVITES_SECTION_LOCATOR =
      By.cssSelector("[data-testid='studio-invites-section']");
  static final By CREATE_INVITE_TOGGLE_LOCATOR =
      By.cssSelector("[data-testid='create-studio-invite-toggle']");
  static final By CREATE_INVITE_FORM_LOCATOR =
      By.cssSelector("[data-testid='create-studio-invite-form']");
  static final By RESTRICTED_EMAIL_INPUT_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-restricted-email-input']");
  static final By LABEL_INPUT_LOCATOR = By.cssSelector("[data-testid='studio-invite-label-input']");
  static final By SUBMIT_CREATE_INVITE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='submit-create-studio-invite-button']");
  static final By MINTED_INVITE_PANEL_LOCATOR =
      By.cssSelector("[data-testid='minted-studio-invite-panel']");
  static final By MINTED_INVITE_LINK_LOCATOR =
      By.cssSelector("[data-testid='minted-studio-invite-link']");
  static final By COPY_INVITE_LINK_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='copy-studio-invite-link-button']");
  static final By COPY_INVITE_FEEDBACK_LOCATOR =
      By.cssSelector("[data-testid='copy-studio-invite-feedback']");
  static final By INVITES_LOADING_LOCATOR =
      By.cssSelector("[data-testid='studio-invites-loading']");
  static final By INVITES_ERROR_LOCATOR = By.cssSelector("[data-testid='studio-invites-error']");
  static final By INVITES_EMPTY_LOCATOR = By.cssSelector("[data-testid='studio-invites-empty']");
  static final By INVITE_LIST_ITEM_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-list-item']");
  static final By INVITE_STATE_BADGE_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-state-badge']");
  static final By INVITE_LABEL_LOCATOR = By.cssSelector("[data-testid='studio-invite-label']");
  static final By INVITE_RESTRICTED_EMAIL_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-restricted-email']");
  static final By INVITE_REDEEMED_STUDIO_ALIAS_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-redeemed-studio-alias']");
  static final By REVOKE_INVITE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='revoke-studio-invite-button']");
  static final By NEXT_PAGE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='studio-invites-next-page-button']");

  private ComposeAdminInvitePanelBrowserSupport() {}

  static AdminInvitesPanelSnapshot awaitAndCapturePanel(RemoteWebDriver driver, Duration timeout) {
    awaitPanelSettled(driver, timeout);
    return capturePanel(driver);
  }

  static boolean hasAdminInvitesPanel(RemoteWebDriver driver) {
    return !driver.findElements(INVITES_SECTION_LOCATOR).isEmpty();
  }

  static MintedInviteBrowserOutcome mintInviteInUi(
      RemoteWebDriver driver,
      @Nullable String restrictedEmail,
      @Nullable String label,
      Duration timeout) {
    awaitPanelSettled(driver, timeout);
    final var priorInviteIds = readRenderedInviteIds(driver);
    final @Nullable String priorMintedLink = readOptionalMintedLink(driver);
    openCreateInviteFormIfClosed(driver, timeout);
    if (restrictedEmail != null) {
      replaceInputValue(driver.findElement(RESTRICTED_EMAIL_INPUT_LOCATOR), restrictedEmail);
    }
    if (label != null) {
      replaceInputValue(driver.findElement(LABEL_INPUT_LOCATOR), label);
    }
    driver.findElement(SUBMIT_CREATE_INVITE_BUTTON_LOCATOR).click();
    awaitMintedInviteDisplayed(driver, priorMintedLink, timeout);
    var magicLinkUrl = readLinkValue(driver.findElement(MINTED_INVITE_LINK_LOCATOR));
    var extractedToken = extractFragmentToken(magicLinkUrl);
    driver.findElement(COPY_INVITE_LINK_BUTTON_LOCATOR).click();
    var copyFeedback = awaitCopyFeedback(driver, timeout);
    awaitNewInviteRowLoaded(driver, priorInviteIds, timeout);
    return new MintedInviteBrowserOutcome(
        magicLinkUrl, extractedToken, copyFeedback, capturePanel(driver));
  }

  static AdminInvitesPanelSnapshot revokeInviteInUi(
      RemoteWebDriver driver, String inviteId, Duration timeout) {
    checkArgument(!inviteId.isBlank(), "inviteId must not be blank");
    awaitPanelSettled(driver, timeout);
    var row = findInviteRowById(driver, inviteId);
    row.findElement(REVOKE_INVITE_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> isInviteRowRevoked(currentDriver, inviteId));
    return capturePanel(driver);
  }

  private static void openCreateInviteFormIfClosed(RemoteWebDriver driver, Duration timeout) {
    if (driver.findElements(CREATE_INVITE_FORM_LOCATOR).isEmpty()) {
      driver.findElement(CREATE_INVITE_TOGGLE_LOCATOR).click();
    }
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(CREATE_INVITE_FORM_LOCATOR).isEmpty()
            && !currentDriver.findElements(SUBMIT_CREATE_INVITE_BUTTON_LOCATOR).isEmpty());
  }

  private static void awaitMintedInviteDisplayed(
      RemoteWebDriver driver, @Nullable String priorMintedLink, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> {
      var panels = currentDriver.findElements(MINTED_INVITE_PANEL_LOCATOR);
      var links = currentDriver.findElements(MINTED_INVITE_LINK_LOCATOR);
      if (panels.isEmpty() || links.isEmpty()) {
        return false;
      }
      var currentLink = readLinkValue(links.getFirst());
      return !currentLink.isBlank() && !currentLink.equals(priorMintedLink);
    });
  }

  private static void awaitNewInviteRowLoaded(
      RemoteWebDriver driver, ImmutableSet<String> priorInviteIds, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        currentDriver.findElements(INVITES_LOADING_LOCATOR).isEmpty()
            && hasInviteRowNotIn(currentDriver, priorInviteIds));
  }

  private static boolean hasInviteRowNotIn(WebDriver driver, ImmutableSet<String> priorInviteIds) {
    for (var item : driver.findElements(INVITE_LIST_ITEM_LOCATOR)) {
      @Nullable String inviteId = item.getDomAttribute("data-invite-id");
      if (inviteId != null && !inviteId.isBlank() && !priorInviteIds.contains(inviteId)) {
        return true;
      }
    }
    return false;
  }

  private static ImmutableSet<String> readRenderedInviteIds(WebDriver driver) {
    var ids = ImmutableSet.<String>builder();
    for (var item : driver.findElements(INVITE_LIST_ITEM_LOCATOR)) {
      @Nullable String inviteId = item.getDomAttribute("data-invite-id");
      if (inviteId != null && !inviteId.isBlank()) {
        ids.add(inviteId);
      }
    }
    return ids.build();
  }

  private static @Nullable String readOptionalMintedLink(WebDriver driver) {
    var links = driver.findElements(MINTED_INVITE_LINK_LOCATOR);
    if (links.isEmpty()) {
      return null;
    }
    var value = readLinkValue(links.getFirst());
    return value.isBlank() ? null : value;
  }

  private static @Nullable String awaitCopyFeedback(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> hasNonBlankText(currentDriver, COPY_INVITE_FEEDBACK_LOCATOR));
    var elements = driver.findElements(COPY_INVITE_FEEDBACK_LOCATOR);
    return elements.isEmpty() ? null : elements.getFirst().getText().trim();
  }

  private static void awaitPanelSettled(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(INVITES_SECTION_LOCATOR).isEmpty()
            && currentDriver.findElements(INVITES_LOADING_LOCATOR).isEmpty()
            && hasSettledPanelContent(currentDriver));
  }

  private static boolean hasSettledPanelContent(WebDriver driver) {
    return !driver.findElements(INVITE_LIST_ITEM_LOCATOR).isEmpty()
        || !driver.findElements(INVITES_EMPTY_LOCATOR).isEmpty()
        || !driver.findElements(INVITES_ERROR_LOCATOR).isEmpty();
  }

  private static AdminInvitesPanelSnapshot capturePanel(RemoteWebDriver driver) {
    var hasPanel = hasAdminInvitesPanel(driver);
    var hasEmpty = !driver.findElements(INVITES_EMPTY_LOCATOR).isEmpty();
    var hasNextPage = !driver.findElements(NEXT_PAGE_BUTTON_LOCATOR).isEmpty();
    var rows = readRenderedInviteRows(driver);
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new AdminInvitesPanelSnapshot(hasPanel, hasEmpty, hasNextPage, rows, errors);
  }

  private static ImmutableList<RenderedInviteRow> readRenderedInviteRows(RemoteWebDriver driver) {
    var rows = ImmutableList.<RenderedInviteRow>builder();
    for (var item : driver.findElements(INVITE_LIST_ITEM_LOCATOR)) {
      @Nullable String inviteId = item.getDomAttribute("data-invite-id");
      checkState(inviteId != null && !inviteId.isBlank(), "Missing data-invite-id on invite row");
      @Nullable String stateAttr = item.getDomAttribute("data-invite-state");
      var state = item.findElement(INVITE_STATE_BADGE_LOCATOR).getText().trim();
      checkState(
          state.equals(stateAttr),
          "Invite row %s data-invite-state '%s' did not match badge '%s'",
          inviteId,
          stateAttr,
          state);
      var label = readOptionalChildText(item, INVITE_LABEL_LOCATOR);
      var restrictedEmail = readOptionalChildText(item, INVITE_RESTRICTED_EMAIL_LOCATOR);
      var redeemedAlias = readOptionalChildText(item, INVITE_REDEEMED_STUDIO_ALIAS_LOCATOR);
      var hasRevoke = !item.findElements(REVOKE_INVITE_BUTTON_LOCATOR).isEmpty();
      rows.add(
          new RenderedInviteRow(inviteId, state, label, restrictedEmail, redeemedAlias, hasRevoke));
    }
    return rows.build();
  }

  private static WebElement findInviteRowById(RemoteWebDriver driver, String inviteId) {
    for (var item : driver.findElements(INVITE_LIST_ITEM_LOCATOR)) {
      if (inviteId.equals(item.getDomAttribute("data-invite-id"))) {
        return item;
      }
    }
    throw new AssertionError("Admin invite row not found for id: " + inviteId);
  }

  private static boolean isInviteRowRevoked(WebDriver driver, String inviteId) {
    for (var item : driver.findElements(INVITE_LIST_ITEM_LOCATOR)) {
      if (inviteId.equals(item.getDomAttribute("data-invite-id"))) {
        var stateAttr = item.getDomAttribute("data-invite-state");
        var badge = item.findElement(INVITE_STATE_BADGE_LOCATOR).getText().trim();
        return "REVOKED".equals(stateAttr)
            && "REVOKED".equals(badge)
            && item.findElements(REVOKE_INVITE_BUTTON_LOCATOR).isEmpty();
      }
    }
    return false;
  }

  private static String readLinkValue(WebElement element) {
    @Nullable String value = element.getDomProperty("value");
    if (value != null && !value.isBlank()) {
      return value.trim();
    }
    return element.getText().trim();
  }

  private static String extractFragmentToken(String magicLinkUrl) {
    var prefix = ComposeStudioInviteBrowserSupport.INVITE_FRAGMENT_PREFIX;
    var index = magicLinkUrl.indexOf(prefix);
    checkState(index >= 0, "Minted magic link missing %s fragment", prefix);
    var token = magicLinkUrl.substring(index + prefix.length());
    checkState(!token.isBlank(), "Minted magic link token must not be blank");
    return token;
  }

  private static @Nullable String readOptionalChildText(WebElement parent, By locator) {
    var elements = parent.findElements(locator);
    return elements.isEmpty() ? null : elements.getFirst().getText().trim();
  }

  private static boolean hasNonBlankText(WebDriver driver, By locator) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && !elements.getFirst().getText().trim().isEmpty();
  }

  private static void replaceInputValue(WebElement element, String newValue) {
    element.click();
    element.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
    if (!newValue.isEmpty()) {
      element.sendKeys(newValue);
    }
  }

  @Immutable
  record RenderedInviteRow(
      String inviteId,
      String state,
      @Nullable String label,
      @Nullable String restrictedEmail,
      @Nullable String redeemedStudioAlias,
      boolean hasRevokeButton) {}

  @Immutable
  record AdminInvitesPanelSnapshot(
      boolean hasPanel,
      boolean hasEmptyNotice,
      boolean hasNextPageButton,
      ImmutableList<RenderedInviteRow> invites,
      ImmutableList<String> severeConsoleErrors) {}

  @Immutable
  record MintedInviteBrowserOutcome(
      String magicLinkUrl,
      String extractedRawToken,
      @Nullable String copyFeedbackText,
      AdminInvitesPanelSnapshot updatedPanel) {

    @Override
    public String toString() {
      return "MintedInviteBrowserOutcome[magicLinkUrl=[REDACTED], extractedRawToken=[REDACTED]"
          + ", copyFeedbackText="
          + copyFeedbackText
          + "]";
    }
  }
}
