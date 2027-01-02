package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.net.URL;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import org.jspecify.annotations.Nullable;
import org.openqa.selenium.By;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.logging.LogEntry;
import org.openqa.selenium.logging.LogType;
import org.openqa.selenium.logging.LoggingPreferences;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ContainerState;
import org.testcontainers.selenium.BrowserWebDriverContainer;
import org.testcontainers.utility.DockerImageName;

final class ComposeBrowserSupport implements AutoCloseable {

  private static final Logger logger = LoggerFactory.getLogger(ComposeBrowserSupport.class);
  private static final DockerImageName CHROMIUM_IMAGE =
      DockerImageName.parse(
              "selenium/standalone-chromium:156.0-chromedriver-156.0-grid-4.55.0-20261212")
          .asCompatibleSubstituteFor("selenium/standalone-chrome");
  private static final long SHARED_MEMORY_BYTES = 536_870_912L;
  static final String HAPROXY_INTERNAL_URL = "http://haproxy:8080/";
  private static final String INTERNAL_NETWORK_NAME = "tayt-internal";
  private static final By HEALTH_STATUS_LOCATOR = By.cssSelector("[data-testid='health-status']");
  private static final By HEADER_LOCATOR = By.tagName("header");
  private static final By MAIN_LOCATOR = By.tagName("main");

  private static final ReentrantLock lifecycleLock = new ReentrantLock();
  private static final FixtureFailFastGuard browserStartupGuard =
      FixtureFailFastGuard.create(
          "Testcontainers Chromium browser previously failed to start; failing fast instead of"
              + " retrying browser container startup");

  @GuardedBy("lifecycleLock")
  private static @Nullable ComposeBrowserSupport activeBrowser;

  @GuardedBy("lifecycleLock")
  private static boolean shutdownHookRegistered;

  private final BrowserWebDriverContainer browserContainer;
  private final String networkName;

  private ComposeBrowserSupport(BrowserWebDriverContainer browserContainer, String networkName) {
    this.browserContainer = browserContainer;
    this.networkName = networkName;
  }

  private static ComposeBrowserSupport create(
      BrowserWebDriverContainer browserContainer, String networkName) {
    return new ComposeBrowserSupport(browserContainer, networkName);
  }

  static ComposeBrowserSupport acquire(ServingStackFixture fixture) {
    browserStartupGuard.throwIfFailed();
    var targetNetwork = resolveComposeNetworkName(fixture.haproxyContainer());
    @Nullable ComposeBrowserSupport staleBrowser = null;
    ComposeBrowserSupport currentBrowser;
    lifecycleLock.lock();
    try {
      browserStartupGuard.throwIfFailed();
      if (activeBrowser != null && !activeBrowser.networkName.equals(targetNetwork)) {
        staleBrowser = activeBrowser;
        activeBrowser = null;
      }
      if (activeBrowser == null) {
        activeBrowser = startBrowserContainerOrRecordFailure(targetNetwork);
        registerShutdownHookIfNeeded();
      }
      currentBrowser = activeBrowser;
    } finally {
      lifecycleLock.unlock();
    }
    if (staleBrowser != null) {
      staleBrowser.close();
    }
    return currentBrowser;
  }

  static void shutdownIfStarted() {
    @Nullable ComposeBrowserSupport toClose;
    lifecycleLock.lock();
    try {
      toClose = activeBrowser;
      activeBrowser = null;
      browserStartupGuard.reset();
    } finally {
      lifecycleLock.unlock();
    }
    if (toClose != null) {
      toClose.close();
    }
  }

  BrowserHealthView loadHomeAndAwaitStatus(String expectedStatus, Duration timeout) {
    var driver = openHeadlessDriver();
    return executeSessionAndQuit(driver, expectedStatus, timeout);
  }

  RemoteWebDriver openHeadlessDriver() {
    var seleniumUrl = requireSeleniumAddress();
    return createDriver(seleniumUrl, createHeadlessChromeOptions());
  }

  private static BrowserHealthView executeSessionAndQuit(
      RemoteWebDriver driver, String expectedStatus, Duration timeout) {
    try {
      awaitStatusBadge(driver, expectedStatus, timeout);
      return readHealthView(driver, expectedStatus);
    } finally {
      driver.quit();
    }
  }

  private static void awaitStatusBadge(
      RemoteWebDriver driver, String expectedStatus, Duration timeout) {
    driver.get(HAPROXY_INTERNAL_URL);
    var wait = createWait(driver, timeout);
    wait.until(currentDriver ->
        expectedStatus.equals(currentDriver.findElement(HEALTH_STATUS_LOCATOR).getText().trim()));
  }

  private static BrowserHealthView readHealthView(RemoteWebDriver driver, String expectedStatus) {
    var title = driver.getTitle();
    var headers = driver.findElements(HEADER_LOCATOR);
    var hasHeader = !headers.isEmpty();
    var headerText = hasHeader ? headers.getFirst().getText() : "";
    var hasMain = !driver.findElements(MAIN_LOCATOR).isEmpty();
    var statusText = driver.findElement(HEALTH_STATUS_LOCATOR).getText().trim();
    var unexpectedErrors = readUnexpectedConsoleErrors(driver, expectedStatus);
    return new BrowserHealthView(
        title, hasHeader, headerText, hasMain, statusText, unexpectedErrors);
  }

  static ImmutableList<String> readUnexpectedConsoleErrors(
      RemoteWebDriver driver, @Nullable String expectedStatus) {
    var entries = driver.manage().logs().get(LogType.BROWSER).getAll();
    var builder = ImmutableList.<String>builder();
    for (LogEntry entry : entries) {
      if (entry.getLevel().intValue() >= Level.SEVERE.intValue()
          && !isExpectedHealthDownLog(entry.getMessage(), expectedStatus)) {
        builder.add(entry.getMessage());
      }
    }
    return builder.build();
  }

  private static boolean isExpectedHealthDownLog(String message, @Nullable String expectedStatus) {
    return "DOWN".equals(expectedStatus) && message.contains("/healthz") && message.contains("500");
  }

  @Override
  public void close() {
    logger.info("Stopping shared Testcontainers Chromium browser on network {}", networkName);
    browserContainer.stop();
  }

  private URL requireSeleniumAddress() {
    @Nullable URL address = browserContainer.getSeleniumAddress();
    if (address == null) {
      throw new IllegalStateException("Testcontainers Chromium returned a null Selenium address");
    }
    return address;
  }

  private static ComposeBrowserSupport startBrowserContainerOrRecordFailure(String networkName) {
    try {
      return startBrowserContainer(networkName);
    } catch (RuntimeException | Error failure) {
      browserStartupGuard.recordFailure(failure);
      throw failure;
    }
  }

  private static ComposeBrowserSupport startBrowserContainer(String networkName) {
    var container = createBrowserContainer(networkName);
    container.start();
    return create(container, networkName);
  }

  private static BrowserWebDriverContainer createBrowserContainer(String networkName) {
    return new BrowserWebDriverContainer(CHROMIUM_IMAGE)
        .withNetworkMode(networkName)
        .withSharedMemorySize(SHARED_MEMORY_BYTES)
        .withEnv("no_proxy", "localhost,haproxy,oidc-stub")
        .withEnv("NO_PROXY", "localhost,haproxy,oidc-stub");
  }

  private static ChromeOptions createHeadlessChromeOptions() {
    var options = new ChromeOptions();
    // --no-sandbox is required when Chromium runs unprivileged inside a Docker test container.
    options.addArguments("--headless=new", "--no-sandbox");
    var loggingPreferences = new LoggingPreferences();
    loggingPreferences.enable(LogType.BROWSER, Level.SEVERE);
    options.setCapability("goog:loggingPrefs", loggingPreferences);
    return options;
  }

  private static RemoteWebDriver createDriver(URL seleniumUrl, ChromeOptions options) {
    return new RemoteWebDriver(seleniumUrl, options);
  }

  static WebDriverWait createWait(RemoteWebDriver driver, Duration timeout) {
    var wait = new WebDriverWait(driver, timeout);
    wait.ignoring(StaleElementReferenceException.class);
    return wait;
  }

  private static String resolveComposeNetworkName(ContainerState haproxyContainer) {
    var inspection =
        haproxyContainer
            .getDockerClient()
            .inspectContainerCmd(haproxyContainer.getContainerId())
            .exec();
    var networkSettings = inspection.getNetworkSettings();
    var networks = networkSettings != null ? networkSettings.getNetworks() : null;
    return selectInternalNetworkName(networks);
  }

  private static String selectInternalNetworkName(@Nullable Map<String, ?> networks) {
    if (networks == null || networks.isEmpty()) {
      throw new IllegalStateException("HAProxy container is not attached to any Docker network");
    }
    if (networks.size() == 1) {
      return networks.keySet().iterator().next();
    }
    for (var name : networks.keySet()) {
      if (INTERNAL_NETWORK_NAME.equals(name) || name.endsWith("_" + INTERNAL_NETWORK_NAME)) {
        return name;
      }
    }
    throw new IllegalStateException(
        "Unable to identify " + INTERNAL_NETWORK_NAME + " network among: " + networks.keySet());
  }

  @GuardedBy("lifecycleLock")
  private static void registerShutdownHookIfNeeded() {
    if (!shutdownHookRegistered) {
      Runtime.getRuntime()
          .addShutdownHook(
              Thread.ofPlatform()
                  .name("tayt-browser-shutdown")
                  .unstarted(ComposeBrowserSupport::shutdownIfStarted));
      shutdownHookRegistered = true;
    }
  }

  @Immutable
  record BrowserHealthView(
      String title,
      boolean hasHeader,
      String headerText,
      boolean hasMain,
      String statusText,
      ImmutableList<String> unexpectedConsoleErrors) {}
}
