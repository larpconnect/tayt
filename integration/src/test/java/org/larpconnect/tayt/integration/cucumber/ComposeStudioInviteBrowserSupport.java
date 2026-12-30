package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import java.util.logging.Level;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.DismissInviteOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.DuplicateAliasRecoveryOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.InviteRedemptionBrowserOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.OnboardingInviteSnapshot;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.OrdinaryLogoutOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.SignedOutInviteSnapshot;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.SwitchAccountOutcome;
import org.larpconnect.tayt.integration.cucumber.ComposeStudioInviteBrowserSnapshots.WorkspaceInviteSnapshot;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.logging.LogEntry;
import org.openqa.selenium.logging.LogType;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeStudioInviteBrowserSupport {

  static final String PENDING_INVITE_STORAGE_KEY = "tayt.pendingStudioInviteToken";
  static final String INVITE_FRAGMENT_PREFIX = "#invite=";

  static final By INVITE_BANNER_LOCATOR = By.cssSelector("[data-testid='studio-invite-banner']");
  static final By INVITE_BANNER_MESSAGE_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-banner-message']");
  static final By INVITE_BANNER_EXPIRE_TIME_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-banner-expire-time']");
  static final By SWITCH_ACCOUNT_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-switch-account-button']");
  static final By DISMISS_INVITE_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='studio-invite-dismiss-button']");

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
  private static final By SUBMIT_CREATE_STUDIO_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='submit-create-studio-button']");
  private static final By CREATE_STUDIO_SUCCESS_LOCATOR =
      By.cssSelector("[data-testid='create-studio-success']");
  private static final By CREATE_STUDIO_ERROR_LOCATOR =
      By.cssSelector("[data-testid='create-studio-error']");
  private static final By STUDIOS_LOADING_LOCATOR =
      By.cssSelector("[data-testid='studios-loading']");
  private static final By COMPLETE_ONBOARDING_BUTTON_LOCATOR =
      By.cssSelector("[data-testid='complete-onboarding-button']");
  private static final By PRONOUN_PRESETS_LOADING_LOCATOR =
      By.cssSelector("[data-testid='pronoun-presets-loading']");
  private static final ImmutableSet<String> SIGNED_OUT_BANNER_STATUSES =
      ImmutableSet.of("pending-auth", "INVALID_TOKEN");
  private static final ImmutableSet<String> SETTLED_WORKSPACE_BANNER_STATUSES =
      ImmutableSet.of(
          "USABLE",
          "EMAIL_MISMATCH",
          "EXPIRED",
          "ALREADY_REDEEMED",
          "REVOKED",
          "INVALID_TOKEN",
          "ERROR");

  private ComposeStudioInviteBrowserSupport() {}

  static ActiveInviteBrowserSession openMagicLinkWhileSignedOut(
      ComposeBrowserSupport browser, String magicLinkUrl, Duration timeout) {
    checkArgument(!magicLinkUrl.isBlank(), "magicLinkUrl must not be blank");
    var driver = browser.openHeadlessDriver();
    try {
      driver.get(magicLinkUrl);
      awaitSignedOutScrubbedWithBanner(driver, timeout);
      var arrival = captureSignedOutInvite(driver);
      return new ActiveInviteBrowserSession(driver, arrival);
    } catch (RuntimeException | Error ex) {
      driver.quit();
      throw ex;
    }
  }

  static OnboardingInviteSnapshot signInFromSignedOutExpectingOnboarding(
      RemoteWebDriver driver, Duration timeout) {
    driver.findElement(ComposeAuthBrowserSupport.GOOGLE_LOGIN_LINK_LOCATOR).click();
    awaitOnboardingWithBanner(driver, timeout);
    return captureOnboardingInvite(driver);
  }

  static WorkspaceInviteSnapshot signInFromSignedOutExpectingWorkspace(
      RemoteWebDriver driver, Duration timeout) {
    driver.findElement(ComposeAuthBrowserSupport.GOOGLE_LOGIN_LINK_LOCATOR).click();
    awaitWorkspaceWithSettledInviteBanner(driver, timeout);
    return captureWorkspaceInvite(driver, timeout);
  }

  static WorkspaceInviteSnapshot completeOnboardingAndAwaitInvite(
      RemoteWebDriver driver, @Nullable String pronounChipLabel, Duration timeout) {
    if (pronounChipLabel != null) {
      selectPronounChip(driver, pronounChipLabel);
    }
    driver.findElement(COMPLETE_ONBOARDING_BUTTON_LOCATOR).click();
    awaitWorkspaceWithSettledInviteBanner(driver, timeout);
    return captureWorkspaceInvite(driver, timeout);
  }

  static SwitchAccountOutcome clickSwitchAccountAndAwaitSignedOut(
      RemoteWebDriver driver, Duration timeout) {
    driver.findElement(SWITCH_ACCOUNT_BUTTON_LOCATOR).click();
    awaitSignedOutScrubbedWithBanner(driver, timeout);
    var cookieStillPresent =
        driver.manage().getCookieNamed(ComposeAuthBrowserSupport.SESSION_COOKIE_NAME) != null;
    return new SwitchAccountOutcome(cookieStillPresent, captureSignedOutInvite(driver));
  }

  static OrdinaryLogoutOutcome clickOrdinarySignOutAndAwaitSignedOut(
      RemoteWebDriver driver, Duration timeout) {
    driver.findElement(ComposeAuthBrowserSupport.LOGOUT_BUTTON_LOCATOR).click();
    awaitSignedOutWithoutBanner(driver, timeout);
    var cookieStillPresent =
        driver.manage().getCookieNamed(ComposeAuthBrowserSupport.SESSION_COOKIE_NAME) != null;
    return new OrdinaryLogoutOutcome(cookieStillPresent, captureSignedOutInvite(driver));
  }

  static DismissInviteOutcome clickDismissInviteBanner(RemoteWebDriver driver, Duration timeout) {
    driver.findElement(DISMISS_INVITE_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> currentDriver.findElements(INVITE_BANNER_LOCATOR).isEmpty());
    var token = readPendingInviteToken(driver);
    var hasBanner = !driver.findElements(INVITE_BANNER_LOCATOR).isEmpty();
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new DismissInviteOutcome(token, hasBanner, errors);
  }

  static InviteRedemptionBrowserOutcome redeemInviteViaCreateStudioForm(
      RemoteWebDriver driver,
      String displayName,
      @Nullable String customAlias,
      @Nullable String description,
      Duration timeout) {
    checkArgument(!displayName.isBlank(), "displayName must not be blank");
    var opened = openCreateFormAndFill(driver, displayName, customAlias, description, timeout);
    driver.findElement(SUBMIT_CREATE_STUDIO_BUTTON_LOCATOR).click();
    return awaitRedemptionSuccess(
        driver, opened.derivedAlias(), opened.hadOwnerEmailInput(), timeout);
  }

  static DuplicateAliasRecoveryOutcome submitDuplicateAliasAndVerifyInvitePreserved(
      RemoteWebDriver driver,
      String displayName,
      String conflictingAlias,
      String replacementAlias,
      Duration timeout) {
    checkArgument(!displayName.isBlank(), "displayName must not be blank");
    checkArgument(!conflictingAlias.isBlank(), "conflictingAlias must not be blank");
    checkArgument(!replacementAlias.isBlank(), "replacementAlias must not be blank");
    final var opened = openCreateFormAndFill(driver, displayName, conflictingAlias, null, timeout);
    driver.findElement(SUBMIT_CREATE_STUDIO_BUTTON_LOCATOR).click();
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> hasNonBlankText(currentDriver, CREATE_STUDIO_ERROR_LOCATOR));
    var duplicateError = driver.findElement(CREATE_STUDIO_ERROR_LOCATOR).getText().trim();
    var formStayedOpen = !driver.findElements(CREATE_STUDIO_FORM_LOCATOR).isEmpty();
    var tokenAfterError = readPendingInviteToken(driver);
    var unexpectedErrorsDuringConflict = drainUnexpectedErrorsDuringDuplicateConflict(driver);
    replaceInputValue(driver.findElement(ALIAS_INPUT_LOCATOR), replacementAlias);
    driver.findElement(SUBMIT_CREATE_STUDIO_BUTTON_LOCATOR).click();
    var retryOutcome =
        awaitRedemptionSuccess(driver, replacementAlias, opened.hadOwnerEmailInput(), timeout);
    return new DuplicateAliasRecoveryOutcome(
        duplicateError,
        tokenAfterError,
        formStayedOpen,
        unexpectedErrorsDuringConflict,
        retryOutcome);
  }

  static @Nullable String readPendingInviteToken(RemoteWebDriver driver) {
    @Nullable Object raw =
        driver.executeScript(
            "return window.sessionStorage.getItem(arguments[0]);", PENDING_INVITE_STORAGE_KEY);
    return raw instanceof String token ? token : null;
  }

  static String readCurrentUrl(RemoteWebDriver driver) {
    @Nullable String url = driver.getCurrentUrl();
    return url == null ? "" : url;
  }

  private static OpenedCreateForm openCreateFormAndFill(
      RemoteWebDriver driver,
      String displayName,
      @Nullable String customAlias,
      @Nullable String description,
      Duration timeout) {
    awaitCreateStudioToggleReady(driver, timeout);
    driver.findElement(CREATE_STUDIO_TOGGLE_LOCATOR).click();
    awaitCreateFormOpen(driver, timeout);
    final var hadOwnerEmail = !driver.findElements(OWNER_EMAIL_INPUT_LOCATOR).isEmpty();
    replaceInputValue(driver.findElement(DISPLAY_NAME_INPUT_LOCATOR), displayName);
    var derivedAlias = readInputValue(driver.findElement(ALIAS_INPUT_LOCATOR));
    if (customAlias != null) {
      replaceInputValue(driver.findElement(ALIAS_INPUT_LOCATOR), customAlias);
    }
    if (description != null) {
      replaceInputValue(driver.findElement(DESCRIPTION_INPUT_LOCATOR), description);
    }
    return new OpenedCreateForm(derivedAlias, hadOwnerEmail);
  }

  private static void awaitCreateStudioToggleReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver -> {
      var toggles = currentDriver.findElements(CREATE_STUDIO_TOGGLE_LOCATOR);
      return currentDriver.findElements(STUDIOS_LOADING_LOCATOR).isEmpty()
          && !toggles.isEmpty()
          && toggles.getFirst().isDisplayed();
    });
  }

  private static InviteRedemptionBrowserOutcome awaitRedemptionSuccess(
      RemoteWebDriver driver, String derivedAlias, boolean hadOwnerEmail, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        currentDriver.findElements(CREATE_STUDIO_FORM_LOCATOR).isEmpty()
            && currentDriver.findElements(STUDIOS_LOADING_LOCATOR).isEmpty()
            && currentDriver.findElements(INVITE_BANNER_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, CREATE_STUDIO_SUCCESS_LOCATOR));
    var successNotice = driver.findElement(CREATE_STUDIO_SUCCESS_LOCATOR).getText().trim();
    var remainingToken = readPendingInviteToken(driver);
    var hasBanner = !driver.findElements(INVITE_BANNER_LOCATOR).isEmpty();
    var workspace = ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(driver, timeout);
    return new InviteRedemptionBrowserOutcome(
        derivedAlias, hadOwnerEmail, successNotice, remainingToken, hasBanner, workspace);
  }

  private static void awaitSignedOutScrubbedWithBanner(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        isUrlScrubbedOnAppOrigin(currentDriver)
            && isSignedOutViewReady(currentDriver)
            && isSignedOutBannerReady(currentDriver));
  }

  private static void awaitSignedOutWithoutBanner(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        isUrlScrubbedOnAppOrigin(currentDriver)
            && isSignedOutViewReady(currentDriver)
            && currentDriver.findElements(INVITE_BANNER_LOCATOR).isEmpty());
  }

  private static void awaitOnboardingWithBanner(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        isUrlScrubbedOnAppOrigin(currentDriver)
            && isOnboardingFormReady(currentDriver)
            && "pending-onboarding".equals(readBannerStatus(currentDriver)));
  }

  private static void awaitWorkspaceWithSettledInviteBanner(
      RemoteWebDriver driver, Duration timeout) {
    ComposeAuthBrowserSupport.awaitSignedInViewReady(driver, timeout);
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        isUrlScrubbedOnAppOrigin(currentDriver) && isInviteBannerSettled(currentDriver));
  }

  private static void awaitCreateFormOpen(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        !currentDriver.findElements(CREATE_STUDIO_FORM_LOCATOR).isEmpty()
            && !currentDriver.findElements(DISPLAY_NAME_INPUT_LOCATOR).isEmpty()
            && !currentDriver.findElements(ALIAS_INPUT_LOCATOR).isEmpty());
  }

  private static SignedOutInviteSnapshot captureSignedOutInvite(RemoteWebDriver driver) {
    var hasBanner = !driver.findElements(INVITE_BANNER_LOCATOR).isEmpty();
    return new SignedOutInviteSnapshot(
        readCurrentUrl(driver),
        readPendingInviteToken(driver),
        !driver.findElements(ComposeAuthBrowserSupport.SIGNED_OUT_VIEW_LOCATOR).isEmpty(),
        !driver.findElements(ComposeAuthBrowserSupport.GOOGLE_LOGIN_LINK_LOCATOR).isEmpty(),
        hasBanner,
        readBannerStatus(driver),
        readOptionalText(driver, INVITE_BANNER_MESSAGE_LOCATOR),
        !driver.findElements(DISMISS_INVITE_BUTTON_LOCATOR).isEmpty(),
        ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP"));
  }

  private static OnboardingInviteSnapshot captureOnboardingInvite(RemoteWebDriver driver) {
    return new OnboardingInviteSnapshot(
        readCurrentUrl(driver),
        readPendingInviteToken(driver),
        !driver.findElements(ComposeAuthBrowserSupport.ONBOARDING_VIEW_LOCATOR).isEmpty(),
        !driver.findElements(INVITE_BANNER_LOCATOR).isEmpty(),
        readBannerStatus(driver),
        readOptionalText(driver, INVITE_BANNER_MESSAGE_LOCATOR),
        ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP"));
  }

  private static WorkspaceInviteSnapshot captureWorkspaceInvite(
      RemoteWebDriver driver, Duration timeout) {
    var workspace = ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(driver, timeout);
    return new WorkspaceInviteSnapshot(
        readCurrentUrl(driver),
        readPendingInviteToken(driver),
        !driver.findElements(INVITE_BANNER_LOCATOR).isEmpty(),
        readBannerStatus(driver),
        readOptionalText(driver, INVITE_BANNER_MESSAGE_LOCATOR),
        readOptionalText(driver, INVITE_BANNER_EXPIRE_TIME_LOCATOR),
        !driver.findElements(SWITCH_ACCOUNT_BUTTON_LOCATOR).isEmpty(),
        !driver.findElements(DISMISS_INVITE_BUTTON_LOCATOR).isEmpty(),
        workspace,
        workspace.severeConsoleErrors());
  }

  private static void selectPronounChip(RemoteWebDriver driver, String expectedLabel) {
    for (var chip : driver.findElements(ComposeAuthBrowserSupport.PRONOUN_PRESET_CHIP_LOCATOR)) {
      if (expectedLabel.equals(chip.getText().trim())) {
        chip.click();
        return;
      }
    }
    checkState(false, "Pronoun chip '%s' was not found during invite onboarding", expectedLabel);
  }

  private static boolean isUrlScrubbedOnAppOrigin(WebDriver driver) {
    @Nullable String url = driver.getCurrentUrl();
    return url != null
        && url.startsWith(ComposeBrowserSupport.HAPROXY_INTERNAL_URL)
        && !url.contains("#");
  }

  private static boolean isSignedOutViewReady(WebDriver driver) {
    return hasText(driver, ComposeAuthBrowserSupport.HEALTH_STATUS_LOCATOR, "UP")
        && !driver.findElements(ComposeAuthBrowserSupport.SIGNED_OUT_VIEW_LOCATOR).isEmpty()
        && !driver.findElements(ComposeAuthBrowserSupport.GOOGLE_LOGIN_LINK_LOCATOR).isEmpty()
        && driver.findElements(ComposeAuthBrowserSupport.ONBOARDING_VIEW_LOCATOR).isEmpty()
        && driver.findElements(ComposeAuthBrowserSupport.SIGNED_IN_VIEW_LOCATOR).isEmpty();
  }

  private static boolean isSignedOutBannerReady(WebDriver driver) {
    @Nullable String status = readBannerStatus(driver);
    return status != null
        && SIGNED_OUT_BANNER_STATUSES.contains(status)
        && hasNonBlankText(driver, INVITE_BANNER_MESSAGE_LOCATOR);
  }

  private static boolean isOnboardingFormReady(WebDriver driver) {
    return hasText(driver, ComposeAuthBrowserSupport.HEALTH_STATUS_LOCATOR, "UP")
        && !driver.findElements(ComposeAuthBrowserSupport.ONBOARDING_VIEW_LOCATOR).isEmpty()
        && driver.findElements(PRONOUN_PRESETS_LOADING_LOCATOR).isEmpty()
        && !driver.findElements(ComposeAuthBrowserSupport.PRONOUN_PRESET_CHIP_LOCATOR).isEmpty()
        && hasNonBlankInputValue(driver, ComposeAuthBrowserSupport.DISPLAY_NAME_INPUT_LOCATOR)
        && !driver.findElements(COMPLETE_ONBOARDING_BUTTON_LOCATOR).isEmpty();
  }

  private static boolean isInviteBannerSettled(WebDriver driver) {
    @Nullable String status = readBannerStatus(driver);
    return status != null && SETTLED_WORKSPACE_BANNER_STATUSES.contains(status);
  }

  private static ImmutableList<String> drainUnexpectedErrorsDuringDuplicateConflict(
      RemoteWebDriver driver) {
    var entries = driver.manage().logs().get(LogType.BROWSER).getAll();
    var unexpected = ImmutableList.<String>builder();
    for (LogEntry entry : entries) {
      if (entry.getLevel().intValue() >= Level.SEVERE.intValue()
          && !isExpectedStudioConflictLog(entry.getMessage())) {
        unexpected.add(entry.getMessage());
      }
    }
    return unexpected.build();
  }

  private static boolean isExpectedStudioConflictLog(String message) {
    return message.contains("/api/v1/studios") && message.contains("409");
  }

  private static @Nullable String readBannerStatus(WebDriver driver) {
    var banners = driver.findElements(INVITE_BANNER_LOCATOR);
    return banners.isEmpty() ? null : banners.getFirst().getDomAttribute("data-invite-status");
  }

  private static boolean hasNonBlankInputValue(WebDriver driver, By locator) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && !readInputValue(elements.getFirst()).trim().isEmpty();
  }

  private static @Nullable String readOptionalText(RemoteWebDriver driver, By locator) {
    var elements = driver.findElements(locator);
    return elements.isEmpty() ? null : elements.getFirst().getText().trim();
  }

  private static boolean hasText(WebDriver driver, By locator, String expectedText) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && expectedText.equals(elements.getFirst().getText().trim());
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
  private record OpenedCreateForm(String derivedAlias, boolean hadOwnerEmailInput) {}

  static final class ActiveInviteBrowserSession implements AutoCloseable {

    private final RemoteWebDriver driver;
    private final SignedOutInviteSnapshot arrivalSnapshot;

    private ActiveInviteBrowserSession(
        RemoteWebDriver driver, SignedOutInviteSnapshot arrivalSnapshot) {
      this.driver = driver;
      this.arrivalSnapshot = arrivalSnapshot;
    }

    RemoteWebDriver driver() {
      return driver;
    }

    SignedOutInviteSnapshot arrivalSnapshot() {
      return arrivalSnapshot;
    }

    @Override
    public void close() {
      driver.quit();
    }
  }
}
