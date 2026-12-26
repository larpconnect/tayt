package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class LogoutOriginValidatorTest {
  private final LogoutOriginValidator httpValidator =
      LogoutOriginValidator.create(
          new AuthHttpSettings(
              URI.create("http://localhost:8080"),
              "tayt_session",
              Duration.ofHours(24),
              "tayt_oauth_state"));
  private final LogoutOriginValidator httpsValidator =
      LogoutOriginValidator.create(
          new AuthHttpSettings(
              URI.create("https://skein.example.com"),
              "tayt_session",
              Duration.ofHours(24),
              "tayt_oauth_state"));

  @Test
  void route_matchingOriginAndSameOriginFetchSite_invokesOnAllowed() {
    var outcome =
        httpValidator.route(
            "http://localhost:8080", "same-origin", () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).isEqualTo("allowed");
  }

  @Test
  void route_caseInsensitiveOriginAndSameOriginFetchSite_invokesOnAllowed() {
    var outcome =
        httpValidator.route(
            "HTTP://LOCALHOST:8080",
            " SAME-ORIGIN ",
            () -> "allowed",
            reason -> "denied:" + reason);

    assertThat(outcome).isEqualTo("allowed");
  }

  @Test
  void route_httpsDefaultPortAndSameOrigin_invokesOnAllowed() {
    var outcome =
        httpsValidator.route(
            "https://skein.example.com:443",
            "same-origin",
            () -> "allowed",
            reason -> "denied:" + reason);

    assertThat(outcome).isEqualTo("allowed");
  }

  @Test
  void route_absentOriginAndNoneFetchSite_invokesOnAllowed() {
    var outcome =
        httpValidator.route(null, " NONE ", () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).isEqualTo("allowed");
  }

  @Test
  void route_absentOriginAndAbsentFetchSiteForNonBrowserClient_invokesOnAllowed() {
    var outcome = httpValidator.route(null, null, () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).isEqualTo("allowed");
  }

  @Test
  void route_crossSiteFetchSite_rejectsEvenWithMatchingOrigin() {
    var outcome =
        httpValidator.route(
            "http://localhost:8080", "cross-site", () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).startsWith("denied:Cross-site");
  }

  @Test
  void route_crossSiteFetchSiteMixedCase_rejectsEvenWithoutOrigin() {
    var outcome =
        httpValidator.route(null, " CROSS-SITE ", () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).startsWith("denied:Cross-site");
  }

  @Test
  void route_sameSiteFetchSite_rejectsEvenWithMatchingOrigin() {
    var outcome =
        httpValidator.route(
            "http://localhost:8080", "same-site", () -> "allowed", reason -> "denied:" + reason);

    assertThat(outcome).startsWith("denied:Cross-site");
  }

  @Test
  void route_unknownOrBlankFetchSite_rejects() {
    assertThat(
            httpValidator.route(
                "http://localhost:8080", "unknown", () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Cross-site");
    assertThat(
            httpValidator.route(
                "http://localhost:8080", "   ", () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Cross-site");
  }

  @Test
  void route_mismatchedOrMalformedOrigin_rejectsWithoutCallingAllowed() {
    assertThat(
            httpValidator.route(
                "https://evil.example",
                "same-origin",
                () -> "allowed",
                reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(httpValidator.route("null", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(httpValidator.route("  ", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http://[invalid", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "ftp://localhost:8080", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http:///missing-host", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http://localhost:8080/path", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http://localhost:8080?query=1",
                null,
                () -> "allowed",
                reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http://localhost:8080#frag", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
    assertThat(
            httpValidator.route(
                "http://user@localhost:8080", null, () -> "allowed", reason -> "denied:" + reason))
        .startsWith("denied:Logout request Origin");
  }
}
