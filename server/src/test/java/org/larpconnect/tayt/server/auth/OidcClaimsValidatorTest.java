package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

final class OidcClaimsValidatorTest {
  private static final Instant ISSUED_AT = Instant.parse("2026-12-25T12:00:00Z");
  private static final Instant EXPIRES_AT = ISSUED_AT.plusSeconds(600);

  @Test
  void extractVerifiedIdentity_completeClaims_usesNameAndNormalizesEmail() {
    var jwt =
        buildJwt(
            Map.of(
                "sub", "google-sub-123",
                "email", "  Alice.Example@Gmail.COM  ",
                "email_verified", true,
                "name", "  Alice Example  ",
                "given_name", "Alice"));

    var result = OidcClaimsValidator.extractVerifiedIdentity(jwt);

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity(
                    "google-sub-123", "alice.example@gmail.com", "Alice Example")));
  }

  @Test
  void extractVerifiedIdentity_missingName_fallsBackToGivenNameThenEmailLocalPart() {
    var withGivenName =
        buildJwt(
            Map.of(
                "sub", "sub-1",
                "email", "bob@example.com",
                "email_verified", true,
                "name", "   ",
                "given_name", "  Bob  "));
    var withEmailLocalPart =
        buildJwt(Map.of("sub", "sub-2", "email", "carol@example.com", "email_verified", true));

    assertThat(OidcClaimsValidator.extractVerifiedIdentity(withGivenName))
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("sub-1", "bob@example.com", "Bob")));
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(withEmailLocalPart))
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("sub-2", "carol@example.com", "carol")));
  }

  @Test
  void deriveDisplayName_emailWithoutLocalPart_fallsBackToNormalizedEmail() {
    assertThat(OidcClaimsValidator.deriveDisplayName(null, null, "@example.com"))
        .isEqualTo("@example.com");
    assertThat(OidcClaimsValidator.deriveDisplayName(null, null, " @example.com"))
        .isEqualTo(" @example.com");
    assertThat(OidcClaimsValidator.deriveDisplayName(null, null, "no-at-sign"))
        .isEqualTo("no-at-sign");
  }

  @Test
  void extractVerifiedIdentity_missingOrBlankSubject_rejectsToken() {
    var missingSub = buildJwt(Map.of("email", "a@b.com", "email_verified", true));
    var blankSub = buildJwt(Map.of("sub", "  ", "email", "a@b.com", "email_verified", true));

    assertThat(OidcClaimsValidator.extractVerifiedIdentity(missingSub))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(blankSub))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void extractVerifiedIdentity_unverifiedOrMalformedEmail_failsClosed() {
    var invalidEmails =
        new String[] {
          "a@",
          "@example.com",
          "   @example.com",
          "alice bob@example.com",
          "a@b@example.com",
          "alice@localhost",
          "alice@.example.com",
          "alice@example.com.",
          "alice@ex..ample.com"
        };
    for (var badEmail : invalidEmails) {
      var jwt = buildJwt(Map.of("sub", "s1", "email", badEmail, "email_verified", true));
      assertThat(OidcClaimsValidator.extractVerifiedIdentity(jwt))
          .as("email=%s", badEmail)
          .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    }

    var falseVerified = buildJwt(Map.of("sub", "s1", "email", "a@b.com", "email_verified", false));
    var stringVerified =
        buildJwt(Map.of("sub", "s1", "email", "a@b.com", "email_verified", "true"));
    var missingVerified = buildJwt(Map.of("sub", "s1", "email", "a@b.com"));
    var missingEmail = buildJwt(Map.of("sub", "s1", "email_verified", true));

    assertThat(OidcClaimsValidator.extractVerifiedIdentity(falseVerified))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(stringVerified))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(missingVerified))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(missingEmail))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void extractVerifiedIdentity_oversizedOrControlCharSubOrEmail_rejects() {
    var badSub =
        buildJwt(Map.of("sub", "a".repeat(256), "email", "a@b.com", "email_verified", true));
    var ctrlSub = buildJwt(Map.of("sub", "sub\n1", "email", "a@b.com", "email_verified", true));
    var longEmail =
        buildJwt(
            Map.of("sub", "s1", "email", "a".repeat(245) + "@example.com", "email_verified", true));
    var ctrlEmail = buildJwt(Map.of("sub", "s1", "email", "a\u007F@b.com", "email_verified", true));

    assertThat(OidcClaimsValidator.extractVerifiedIdentity(badSub))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(ctrlSub))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(longEmail))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.extractVerifiedIdentity(ctrlEmail))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void extractVerifiedIdentity_controlCharDisplayNames_fallsBackToEmailLocalPart() {
    var ctrlNames =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                "Bad\r\nName",
                "given_name",
                "Bad\u0000Given"));

    var result = OidcClaimsValidator.extractVerifiedIdentity(ctrlNames);

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "alice")));
  }

  @Test
  void extractVerifiedIdentity_oversizedDisplayName_capsAtMaxLength() {
    var longName =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                "N".repeat(250)));

    var result = OidcClaimsValidator.extractVerifiedIdentity(longName);

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "N".repeat(200))));
  }

  @Test
  void extractVerifiedIdentity_surrogatePairCrossingMaxLength_stepsBackWithoutSplitting() {
    var emoji = Character.toString(0x1F600);
    var nameWithSplitEmoji = "A".repeat(199) + emoji + "Z";
    var jwt =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                nameWithSplitEmoji));

    var result = OidcClaimsValidator.extractVerifiedIdentity(jwt);

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "A".repeat(199))));
  }

  @Test
  void extractVerifiedIdentity_surrogatePairEndingAtMaxLength_preservesCompletePair() {
    var emoji = Character.toString(0x1F600);
    var nameWithCompleteEmoji = "A".repeat(198) + emoji + "Z";
    var jwt =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                nameWithCompleteEmoji));

    var result = OidcClaimsValidator.extractVerifiedIdentity(jwt);

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "A".repeat(198) + emoji)));
  }

  private static Jwt buildJwt(Map<String, Object> claims) {
    var mutableClaims = new LinkedHashMap<String, Object>(claims);
    mutableClaims.putIfAbsent("iss", "https://accounts.google.com");
    return new Jwt("token-value", ISSUED_AT, EXPIRES_AT, Map.of("alg", "RS256"), mutableClaims);
  }
}
