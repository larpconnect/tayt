package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.Cookie;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.remote.RemoteWebDriver;

final class ComposeAuthBrowserSupport {

  static final String SESSION_COOKIE_NAME = "tayt_session";

  private static final By HEALTH_STATUS_LOCATOR = By.cssSelector("[data-testid='health-status']");
  private static final By SIGNED_OUT_VIEW_LOCATOR =
      By.cssSelector("[data-testid='signed-out-view']");
  private static final By GOOGLE_LOGIN_LINK_LOCATOR =
      By.cssSelector("[data-testid='google-login-link']");
  private static final By SIGNED_IN_VIEW_LOCATOR = By.cssSelector("[data-testid='signed-in-view']");
  private static final By USER_DISPLAY_NAME_LOCATOR =
      By.cssSelector("[data-testid='user-display-name']");
  private static final By USER_PRIMARY_EMAIL_LOCATOR =
      By.cssSelector("[data-testid='user-primary-email']");
  private static final By LOGOUT_BUTTON_LOCATOR = By.cssSelector("[data-testid='logout-button']");

  private ComposeAuthBrowserSupport() {}

  static SignedOutViewSnapshot inspectSignedOutHome(
      ComposeBrowserSupport browser, Duration timeout) {
    var driver = browser.openHeadlessDriver();
    try {
      driver.get(ComposeBrowserSupport.HAPROXY_INTERNAL_URL);
      awaitSignedOutViewReady(driver, timeout);
      return captureSignedOutView(driver);
    } finally {
      driver.quit();
    }
  }

  static ActiveAuthBrowserSession openAndSignIn(ComposeBrowserSupport browser, Duration timeout) {
    var driver = browser.openHeadlessDriver();
    try {
      driver.get(ComposeBrowserSupport.HAPROXY_INTERNAL_URL);
      awaitSignedOutViewReady(driver, timeout);
      driver.findElement(GOOGLE_LOGIN_LINK_LOCATOR).click();
      awaitSignedInViewReady(driver, timeout);
      var signedInView = captureSignedInView(driver);
      var cookie = captureSessionCookie(driver);
      return createSession(driver, signedInView, cookie);
    } catch (RuntimeException ex) {
      driver.quit();
      throw ex;
    }
  }

  static LogoutBrowserOutcome clickSignOutAndVerify(
      ActiveAuthBrowserSession session, Duration timeout) {
    var driver = session.driver();
    driver.findElement(LOGOUT_BUTTON_LOCATOR).click();
    awaitSignedOutViewReady(driver, timeout);
    var signedOutView = captureSignedOutView(driver);
    var cookieStillPresent = driver.manage().getCookieNamed(SESSION_COOKIE_NAME) != null;
    return new LogoutBrowserOutcome(signedOutView, cookieStillPresent);
  }

  private static ActiveAuthBrowserSession createSession(
      RemoteWebDriver driver,
      SignedInViewSnapshot signedInView,
      @Nullable SessionCookieSnapshot sessionCookie) {
    return new ActiveAuthBrowserSession(driver, signedInView, sessionCookie);
  }

  private static void awaitSignedOutViewReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        hasText(currentDriver, HEALTH_STATUS_LOCATOR, "UP")
            && !currentDriver.findElements(SIGNED_OUT_VIEW_LOCATOR).isEmpty()
            && !currentDriver.findElements(GOOGLE_LOGIN_LINK_LOCATOR).isEmpty()
            && currentDriver.findElements(SIGNED_IN_VIEW_LOCATOR).isEmpty());
  }

  private static void awaitSignedInViewReady(RemoteWebDriver driver, Duration timeout) {
    var wait = ComposeBrowserSupport.createWait(driver, timeout);
    wait.until(currentDriver ->
        isOnAppOrigin(currentDriver)
            && hasText(currentDriver, HEALTH_STATUS_LOCATOR, "UP")
            && !currentDriver.findElements(SIGNED_IN_VIEW_LOCATOR).isEmpty()
            && hasNonBlankText(currentDriver, USER_DISPLAY_NAME_LOCATOR)
            && hasNonBlankText(currentDriver, USER_PRIMARY_EMAIL_LOCATOR)
            && !currentDriver.findElements(LOGOUT_BUTTON_LOCATOR).isEmpty());
  }

  private static boolean isOnAppOrigin(WebDriver driver) {
    @Nullable String currentUrl = driver.getCurrentUrl();
    return currentUrl != null && currentUrl.startsWith(ComposeBrowserSupport.HAPROXY_INTERNAL_URL);
  }

  private static boolean hasText(WebDriver driver, By locator, String expected) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && expected.equals(elements.getFirst().getText().trim());
  }

  private static boolean hasNonBlankText(WebDriver driver, By locator) {
    var elements = driver.findElements(locator);
    return !elements.isEmpty() && !elements.getFirst().getText().trim().isEmpty();
  }

  private static SignedOutViewSnapshot captureSignedOutView(RemoteWebDriver driver) {
    var healthStatus = driver.findElement(HEALTH_STATUS_LOCATOR).getText().trim();
    var hasSignedOutView = !driver.findElements(SIGNED_OUT_VIEW_LOCATOR).isEmpty();
    var loginLinks = driver.findElements(GOOGLE_LOGIN_LINK_LOCATOR);
    var hasGoogleLoginLink = !loginLinks.isEmpty();
    @Nullable String loginHref =
        hasGoogleLoginLink ? loginLinks.getFirst().getDomAttribute("href") : null;
    var hasSignedInView = !driver.findElements(SIGNED_IN_VIEW_LOCATOR).isEmpty();
    var hasLogoutButton = !driver.findElements(LOGOUT_BUTTON_LOCATOR).isEmpty();
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new SignedOutViewSnapshot(
        healthStatus,
        hasSignedOutView,
        hasGoogleLoginLink,
        loginHref,
        hasSignedInView,
        hasLogoutButton,
        errors);
  }

  private static SignedInViewSnapshot captureSignedInView(RemoteWebDriver driver) {
    var healthStatus = driver.findElement(HEALTH_STATUS_LOCATOR).getText().trim();
    var displayName = driver.findElement(USER_DISPLAY_NAME_LOCATOR).getText().trim();
    var primaryEmail = driver.findElement(USER_PRIMARY_EMAIL_LOCATOR).getText().trim();
    var hasSignedInView = !driver.findElements(SIGNED_IN_VIEW_LOCATOR).isEmpty();
    var hasLogoutButton = !driver.findElements(LOGOUT_BUTTON_LOCATOR).isEmpty();
    var hasSignedOutView = !driver.findElements(SIGNED_OUT_VIEW_LOCATOR).isEmpty();
    var hasGoogleLoginLink = !driver.findElements(GOOGLE_LOGIN_LINK_LOCATOR).isEmpty();
    var errors = ComposeBrowserSupport.readUnexpectedConsoleErrors(driver, "UP");
    return new SignedInViewSnapshot(
        healthStatus,
        displayName,
        primaryEmail,
        hasSignedInView,
        hasLogoutButton,
        hasSignedOutView,
        hasGoogleLoginLink,
        errors);
  }

  private static @Nullable SessionCookieSnapshot captureSessionCookie(RemoteWebDriver driver) {
    @Nullable Cookie cookie = driver.manage().getCookieNamed(SESSION_COOKIE_NAME);
    if (cookie == null) {
      return null;
    }
    return new SessionCookieSnapshot(
        cookie.getName(),
        cookie.getValue(),
        cookie.isHttpOnly(),
        cookie.getSameSite(),
        cookie.getPath());
  }

  static final class ActiveAuthBrowserSession implements AutoCloseable {

    private final RemoteWebDriver driver;
    private final SignedInViewSnapshot signedInView;
    private final @Nullable SessionCookieSnapshot sessionCookie;

    private ActiveAuthBrowserSession(
        RemoteWebDriver driver,
        SignedInViewSnapshot signedInView,
        @Nullable SessionCookieSnapshot sessionCookie) {
      this.driver = driver;
      this.signedInView = signedInView;
      this.sessionCookie = sessionCookie;
    }

    RemoteWebDriver driver() {
      return driver;
    }

    SignedInViewSnapshot signedInView() {
      return signedInView;
    }

    @Nullable SessionCookieSnapshot sessionCookie() {
      return sessionCookie;
    }

    @Override
    public void close() {
      driver.quit();
    }
  }

  @Immutable
  record SignedOutViewSnapshot(
      String healthStatus,
      boolean hasSignedOutView,
      boolean hasGoogleLoginLink,
      @Nullable String loginHref,
      boolean hasSignedInView,
      boolean hasLogoutButton,
      ImmutableList<String> severeConsoleErrors) {}

  @Immutable
  record SignedInViewSnapshot(
      String healthStatus,
      String displayName,
      String primaryEmail,
      boolean hasSignedInView,
      boolean hasLogoutButton,
      boolean hasSignedOutView,
      boolean hasGoogleLoginLink,
      ImmutableList<String> severeConsoleErrors) {}

  @Immutable
  record SessionCookieSnapshot(
      String name,
      String value,
      boolean httpOnly,
      @Nullable String sameSite,
      @Nullable String path) {}

  @Immutable
  record LogoutBrowserOutcome(
      SignedOutViewSnapshot signedOutView, boolean sessionCookieStillPresent) {}
}
