package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cucumber step definitions verifying the Caddy Static Web Tier and headless Chromium UI. */
public final class FrontendStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);
  private static final int FRONTEND_MANAGEMENT_PORT = 8081;
  private static final String MANIFEST_PATH = "/manifest.webmanifest";
  private static final String SECURITY_TXT_PATH = "/.well-known/security.txt";
  private static final String SECURITY_CONTACT =
      "https://github.com/larpconnect/tayt/security/advisories/new";
  private static final String SECURITY_POLICY =
      "https://github.com/larpconnect/tayt/blob/main/SECURITY.md";
  private static final Pattern ASSET_REF_PATTERN =
      Pattern.compile("(?:src|href)=\"(/assets/[^\"]+)\"");
  private static final Pattern EXPIRES_PATTERN = Pattern.compile("(?m)^Expires:\\s*(\\S+)\\s*$");
  private static final Pattern CONTACT_PATTERN = Pattern.compile("(?m)^Contact:\\s*(\\S+)\\s*$");
  private static final Pattern POLICY_PATTERN = Pattern.compile("(?m)^Policy:\\s*(\\S+)\\s*$");
  private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

  private @Nullable StaticBundleSnapshot bundleSnapshot;
  private @Nullable ImmutableMap<String, HttpProbeResponse> capturedResponses;
  private @Nullable ImmutableMap<String, Integer> internalProbeStatuses;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Shuts down the shared Testcontainers headless Chromium container after scenarios complete. */
  @AfterAll
  public static void shutDownBrowser() {
    ComposeBrowserSupport.shutdownIfStarted();
  }

  /** Fetches the web shell, linked static assets, manifest, icon, security.txt, and hardening. */
  @When(
      "an external client inspects the web shell and linked static metadata through the Front Door"
          + " Proxy")
  public void anExternalClientInspectsWebShellAndMetadata() {
    var fixture = ServingStackFixture.acquire();
    var home = fixture.sendRequest("GET", "/");
    var assets = fetchLinkedAssets(fixture, home.body());
    var manifest = fixture.sendRequest("GET", MANIFEST_PATH);
    var icon = fixture.sendRequest("GET", "/icons/icon.svg");
    var securityTxt = fixture.sendRequest("GET", SECURITY_TXT_PATH);
    var publishedPorts = fixture.publishedHostPortsForService("frontend");
    var runtimeHardening =
        ComposeFrontendInspector.inspectRuntimeHardening(fixture.frontendContainer());
    bundleSnapshot =
        new StaticBundleSnapshot(
            home, assets, manifest, icon, securityTxt, publishedPorts, runtimeHardening);
  }

  /** Requests two paths sequentially through the Front Door Proxy and retains both responses. */
  @When("an external client requests both {string} and {string} through the Front Door Proxy")
  public void anExternalClientRequestsBothPaths(String firstPath, String secondPath) {
    var fixture = ServingStackFixture.acquire();
    capturedResponses =
        ImmutableMap.of(
            firstPath, fixture.sendRequest("GET", firstPath),
            secondPath, fixture.sendRequest("GET", secondPath));
  }

  /** Requests three paths sequentially through the Front Door Proxy and retains all responses. */
  @When(
      "an external client requests paths {string}, {string}, and {string} through the Front Door"
          + " Proxy")
  public void anExternalClientRequestsThreePaths(
      String firstPath, String secondPath, String thirdPath) {
    var fixture = ServingStackFixture.acquire();
    capturedResponses =
        ImmutableMap.of(
            firstPath, fixture.sendRequest("GET", firstPath),
            secondPath, fixture.sendRequest("GET", secondPath),
            thirdPath, fixture.sendRequest("GET", thirdPath));
  }

  /** Probes two paths directly against the frontend container internal management port 8081. */
  @When("an internal probe queries the frontend management port for {string} and {string}")
  public void anInternalProbeQueriesFrontendManagementPort(String firstPath, String secondPath) {
    var frontend = ServingStackFixture.acquire().frontendContainer();
    internalProbeStatuses =
        ImmutableMap.of(
            firstPath,
            ComposeFrontendInspector.probeInternalHttpStatus(
                frontend, FRONTEND_MANAGEMENT_PORT, firstPath),
            secondPath,
            ComposeFrontendInspector.probeInternalHttpStatus(
                frontend, FRONTEND_MANAGEMENT_PORT, secondPath));
  }

  /** Asserts the frontend container publishes zero ports and runs hardened non-root read-only. */
  @Then("the frontend service publishes no ports to the host and runs hardened non-root read-only")
  public void theFrontendServiceIsHardenedAndInternalOnly() {
    var snapshot = requireBundleSnapshot();
    assertThat(snapshot.publishedPorts()).as("published host ports on frontend service").isEmpty();
    var hardening = snapshot.runtimeHardening();
    assertThat(hardening.uid()).as("frontend runtime UID must be non-root").isGreaterThan(0);
    assertThat(hardening.gid()).as("frontend runtime GID must be non-root").isGreaterThan(0);
    assertThat(hardening.readonlyRootfs()).as("frontend read-only root filesystem").isTrue();
    assertThat(hardening.droppedCapabilities()).as("frontend dropped capabilities").contains("ALL");
    assertThat(hardening.securityOptions())
        .as("frontend security options")
        .anySatisfy(opt -> assertThat(opt).contains("no-new-privileges"));
  }

  /**
   * Verifies HTTP 200 status and metadata validity for shell, assets, manifest, and security.txt.
   */
  @Then(
      "the web shell, assets, PWA manifest, and RFC 9116 security disclosure return HTTP 200 with"
          + " valid metadata")
  public void theWebShellAndMetadataAreValid() {
    var snapshot = requireBundleSnapshot();
    assertHomeAndAssetsValid(snapshot);
    assertManifestValid(snapshot.manifest());
    assertSecurityTxtValid(snapshot.securityTxt());
  }

  /** Asserts the captured internal management port probe statuses match expectations. */
  @Then(
      "the frontend internal probe returns status {int} for {string} and status {int} for"
          + " {string}")
  public void theFrontendInternalProbeReturnsExpectedStatuses(
      int firstStatus, String firstPath, int secondStatus, String secondPath) {
    var statuses = requireInternalProbeStatuses();
    assertThat(statuses.get(firstPath))
        .as("frontend:8081 status for %s", firstPath)
        .isEqualTo(firstStatus);
    assertThat(statuses.get(secondPath))
        .as("frontend:8081 status for %s", secondPath)
        .isEqualTo(secondStatus);
  }

  /** Asserts a previously captured GET response returned the expected status and HTML type. */
  @Then("GET {string} returns status {int} with HTML media type")
  public void getPathReturnsStatusWithHtmlMediaType(String path, int expectedStatus) {
    var response = requireCapturedResponse(path);
    assertThat(response.statusCode()).as("HTTP status for %s", path).isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized Content-Type for %s", path)
        .isEqualTo("text/html");
  }

  /** Asserts a previously captured GET response returned the expected HTTP status code. */
  @Then("GET {string} returns status {int}")
  public void getPathReturnsStatus(String path, int expectedStatus) {
    var response = requireCapturedResponse(path);
    assertThat(response.statusCode()).as("HTTP status for %s", path).isEqualTo(expectedStatus);
  }

  /** Asserts a previously captured GET response returned expected status JSON reporting status. */
  @Then("GET {string} returns status {int} JSON reporting {string}")
  public void getPathReturnsJsonStatus(
      String path, int expectedStatus, String expectedHealthStatus) {
    var response = requireCapturedResponse(path);
    assertThat(response.statusCode()).as("HTTP status for %s", path).isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized Content-Type for %s", path)
        .isEqualTo("application/json");
    OpenApiContractValidator.assertExclusiveStringField(
        response.body(), "status", expectedHealthStatus);
  }

  /** Asserts a previously captured GET response matches the OpenAPI 3.1 contract and status. */
  @Then("GET {string} returns an OpenAPI-valid status {int} JSON response reporting {string}")
  public void getPathReturnsOpenApiValidJson(
      String path, int expectedStatus, String expectedHealthStatus) {
    var response = requireCapturedResponse(path);
    assertThat(response.statusCode()).as("HTTP status for %s", path).isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized Content-Type for %s", path)
        .isEqualTo("application/json");
    validator()
        .assertValidResponse(
            response.method(),
            response.path(),
            response.statusCode(),
            response.contentType(),
            response.body(),
            response.headers());
    OpenApiContractValidator.assertExclusiveStringField(
        response.body(), "status", expectedHealthStatus);
  }

  /** Verifies headless Chromium renders the Skein shell and expected live health status text. */
  @Then("a headless Chromium browser loading the web shell renders health status {string}")
  public void headlessChromiumBrowserRendersHealthStatus(String expectedStatus) {
    var view =
        ComposeBrowserSupport.acquire(ServingStackFixture.acquire())
            .loadHomeAndAwaitStatus(expectedStatus, BROWSER_TIMEOUT);
    assertThat(view.title()).as("browser document title").isEqualTo("Skein");
    assertThat(view.hasHeader()).as("browser header landmark present").isTrue();
    assertThat(view.headerText()).as("browser header text").contains("Skein");
    assertThat(view.hasMain()).as("browser main landmark present").isTrue();
    assertThat(view.statusText()).as("rendered health status badge").isEqualTo(expectedStatus);
    assertThat(view.unexpectedConsoleErrors())
        .as("unexpected severe Chromium console errors")
        .isEmpty();
  }

  private static ImmutableList<HttpProbeResponse> fetchLinkedAssets(
      ServingStackFixture fixture, String htmlBody) {
    var matcher = ASSET_REF_PATTERN.matcher(htmlBody);
    var results = ImmutableList.<HttpProbeResponse>builder();
    while (matcher.find()) {
      @Nullable String assetPath = matcher.group(1);
      if (assetPath != null) {
        results.add(fixture.sendRequest("GET", assetPath));
      }
    }
    return results.build();
  }

  private static void assertHomeAndAssetsValid(StaticBundleSnapshot snapshot) {
    var home = snapshot.home();
    assertThat(home.statusCode()).as("GET / status").isEqualTo(200);
    assertThat(home.normalizedMediaType()).isEqualTo("text/html");
    assertSecurityHeaders(home);
    assertThat(home.header("cache-control")).isEqualTo("no-cache");
    assertThat(home.body())
        .contains("rel=\"manifest\" href=\"/manifest.webmanifest\"")
        .doesNotContain("serviceWorker");
    assertCompiledAssetsValid(snapshot.assets());
    assertThat(snapshot.icon().statusCode()).as("GET /icons/icon.svg status").isEqualTo(200);
    assertThat(snapshot.icon().normalizedMediaType()).isEqualTo("image/svg+xml");
    assertSecurityHeaders(snapshot.icon());
  }

  private static void assertCompiledAssetsValid(ImmutableList<HttpProbeResponse> assets) {
    assertThat(assets).as("linked /assets/* files").isNotEmpty();
    var hasJavaScript = false;
    var hasStylesheet = false;
    for (var asset : assets) {
      assertThat(asset.statusCode()).as("status for %s", asset.path()).isEqualTo(200);
      assertSecurityHeaders(asset);
      assertThat(asset.header("cache-control"))
          .as("immutable Cache-Control for %s", asset.path())
          .contains("immutable");
      assertThat(asset.body())
          .as("no service worker registration in %s", asset.path())
          .doesNotContain("serviceWorker.register");
      if (asset.path().endsWith(".js")) {
        hasJavaScript = true;
        assertThat(asset.normalizedMediaType())
            .as("JS Content-Type for %s", asset.path())
            .isIn("text/javascript", "application/javascript");
      } else if (asset.path().endsWith(".css")) {
        hasStylesheet = true;
        assertThat(asset.normalizedMediaType())
            .as("CSS Content-Type for %s", asset.path())
            .isEqualTo("text/css");
      }
    }
    assertThat(hasJavaScript).as("compiled JS asset present").isTrue();
    assertThat(hasStylesheet).as("compiled CSS asset present").isTrue();
  }

  private static void assertSecurityHeaders(HttpProbeResponse response) {
    assertThat(response.header("x-content-type-options"))
        .as("X-Content-Type-Options for %s", response.path())
        .isEqualTo("nosniff");
    assertThat(response.header("content-security-policy"))
        .as("Content-Security-Policy for %s", response.path())
        .contains("default-src 'self'");
    assertThat(response.header("server"))
        .as("Server banner suppressed for %s", response.path())
        .isNull();
  }

  private static void assertManifestValid(HttpProbeResponse manifestResponse) {
    assertThat(manifestResponse.statusCode()).as("manifest HTTP status").isEqualTo(200);
    assertThat(manifestResponse.normalizedMediaType())
        .as("manifest media type")
        .isEqualTo("application/manifest+json");
    assertThat(manifestResponse.header("cache-control")).isEqualTo("no-cache");
    JsonNode manifestJson = JSON_MAPPER.readTree(manifestResponse.body());
    assertThat(manifestJson.path("name").asString("")).isEqualTo("Skein");
    assertThat(manifestJson.path("short_name").asString("")).isEqualTo("Skein");
    assertThat(manifestJson.path("start_url").asString("")).isEqualTo("/");
    assertThat(manifestJson.path("display").asString("")).isEqualTo("standalone");
    var icons = manifestJson.path("icons");
    assertThat(icons.isArray()).as("manifest icons array").isTrue();
    assertThat(icons.size()).isGreaterThan(0);
    assertThat(icons.path(0).path("src").asString("")).isEqualTo("/icons/icon.svg");
  }

  private static void assertSecurityTxtValid(HttpProbeResponse securityResponse) {
    assertThat(securityResponse.statusCode()).as("security.txt HTTP status").isEqualTo(200);
    assertThat(securityResponse.normalizedMediaType())
        .as("security.txt media type")
        .isEqualTo("text/plain");
    assertThat(securityResponse.contentType())
        .as("security.txt charset")
        .isNotNull()
        .satisfies(ct -> assertThat(ct.toLowerCase(Locale.ROOT)).contains("charset=utf-8"));
    assertThat(securityResponse.header("cache-control")).isEqualTo("no-cache");
    var contactMatcher = CONTACT_PATTERN.matcher(securityResponse.body());
    assertThat(contactMatcher.find()).as("Contact directive present").isTrue();
    assertThat(contactMatcher.group(1)).isEqualTo(SECURITY_CONTACT);
    var policyMatcher = POLICY_PATTERN.matcher(securityResponse.body());
    assertThat(policyMatcher.find()).as("Policy directive present").isTrue();
    assertThat(policyMatcher.group(1)).isEqualTo(SECURITY_POLICY);
    var expiresMatcher = EXPIRES_PATTERN.matcher(securityResponse.body());
    assertThat(expiresMatcher.find()).as("Expires directive present").isTrue();
    @Nullable String expiresValue = expiresMatcher.group(1);
    assertThat(expiresValue).isNotNull();
    assertThat(Instant.parse(expiresValue)).isAfter(Instant.now());
  }

  private StaticBundleSnapshot requireBundleSnapshot() {
    if (bundleSnapshot == null) {
      throw new AssertionError("No static bundle snapshot has been captured in this scenario");
    }
    return bundleSnapshot;
  }

  private HttpProbeResponse requireCapturedResponse(String path) {
    @Nullable HttpProbeResponse response =
        capturedResponses != null ? capturedResponses.get(path) : null;
    if (response == null) {
      throw new AssertionError("No response recorded for path: " + path);
    }
    return response;
  }

  private ImmutableMap<String, Integer> requireInternalProbeStatuses() {
    if (internalProbeStatuses == null) {
      throw new AssertionError("No internal probe statuses captured in this scenario");
    }
    return internalProbeStatuses;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }

  private record StaticBundleSnapshot(
      HttpProbeResponse home,
      ImmutableList<HttpProbeResponse> assets,
      HttpProbeResponse manifest,
      HttpProbeResponse icon,
      HttpProbeResponse securityTxt,
      ImmutableSet<Integer> publishedPorts,
      ComposeFrontendInspector.FrontendRuntimeHardening runtimeHardening) {}
}
