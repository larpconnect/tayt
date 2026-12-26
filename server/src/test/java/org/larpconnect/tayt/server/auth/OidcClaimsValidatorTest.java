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
  void validateAndExtract_completeClaims_usesNameAndNormalizesEmail() {
    var jwt =
        buildJwt(
            Map.of(
                "sub", "google-sub-123",
                "nonce", "expected-nonce",
                "email", "  Alice.Example@Gmail.COM  ",
                "email_verified", true,
                "name", "  Alice Example  ",
                "given_name", "Alice"));

    var result = OidcClaimsValidator.validateAndExtract(jwt, "expected-nonce");

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity(
                    "google-sub-123", "alice.example@gmail.com", "Alice Example")));
  }

  @Test
  void validateAndExtract_missingName_fallsBackToGivenNameThenEmailLocalPart() {
    var withGivenName =
        buildJwt(
            Map.of(
                "sub", "sub-1",
                "nonce", "n1",
                "email", "bob@example.com",
                "email_verified", true,
                "name", "   ",
                "given_name", "  Bob  "));
    var withEmailLocalPart =
        buildJwt(
            Map.of(
                "sub", "sub-2",
                "nonce", "n2",
                "email", "carol@example.com",
                "email_verified", true));

    assertThat(OidcClaimsValidator.validateAndExtract(withGivenName, "n1"))
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("sub-1", "bob@example.com", "Bob")));
    assertThat(OidcClaimsValidator.validateAndExtract(withEmailLocalPart, "n2"))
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
  void validateAndExtract_invalidOrMissingNonce_rejectsToken() {
    var missingNonce = buildJwt(Map.of("sub", "s1", "email", "a@b.com", "email_verified", true));
    var blankNonce =
        buildJwt(Map.of("sub", "s1", "nonce", "  ", "email", "a@b.com", "email_verified", true));
    var wrongNonce =
        buildJwt(Map.of("sub", "s1", "nonce", "other", "email", "a@b.com", "email_verified", true));

    assertThat(OidcClaimsValidator.validateAndExtract(missingNonce, "expected"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(blankNonce, "expected"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(wrongNonce, "expected"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(wrongNonce, "   "))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void validateAndExtract_missingOrBlankSubject_rejectsToken() {
    var missingSub = buildJwt(Map.of("nonce", "n1", "email", "a@b.com", "email_verified", true));
    var blankSub =
        buildJwt(Map.of("sub", "  ", "nonce", "n1", "email", "a@b.com", "email_verified", true));

    assertThat(OidcClaimsValidator.validateAndExtract(missingSub, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(blankSub, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void validateAndExtract_unverifiedOrMalformedEmail_failsClosed() {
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
      var jwt =
          buildJwt(Map.of("sub", "s1", "nonce", "n1", "email", badEmail, "email_verified", true));
      assertThat(OidcClaimsValidator.validateAndExtract(jwt, "n1"))
          .as("email=%s", badEmail)
          .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    }

    var falseVerified =
        buildJwt(Map.of("sub", "s1", "nonce", "n1", "email", "a@b.com", "email_verified", false));
    var stringVerified =
        buildJwt(Map.of("sub", "s1", "nonce", "n1", "email", "a@b.com", "email_verified", "true"));
    var missingVerified = buildJwt(Map.of("sub", "s1", "nonce", "n1", "email", "a@b.com"));
    var missingEmail = buildJwt(Map.of("sub", "s1", "nonce", "n1", "email_verified", true));

    assertThat(OidcClaimsValidator.validateAndExtract(falseVerified, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(stringVerified, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(missingVerified, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(missingEmail, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void validateAndExtract_oversizedOrControlCharSubOrEmail_rejects() {
    var badSub =
        buildJwt(
            Map.of(
                "sub", "a".repeat(256), "nonce", "n1", "email", "a@b.com", "email_verified", true));
    var ctrlSub =
        buildJwt(
            Map.of("sub", "sub\n1", "nonce", "n1", "email", "a@b.com", "email_verified", true));
    var longEmail =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "nonce",
                "n1",
                "email",
                "a".repeat(245) + "@example.com",
                "email_verified",
                true));
    var ctrlEmail =
        buildJwt(
            Map.of("sub", "s1", "nonce", "n1", "email", "a\u007F@b.com", "email_verified", true));

    assertThat(OidcClaimsValidator.validateAndExtract(badSub, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(ctrlSub, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(longEmail, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
    assertThat(OidcClaimsValidator.validateAndExtract(ctrlEmail, "n1"))
        .isInstanceOf(IdTokenVerificationResult.Rejected.class);
  }

  @Test
  void validateAndExtract_controlCharDisplayNames_fallsBackToEmailLocalPart() {
    var ctrlNames =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "nonce",
                "n1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                "Bad\r\nName",
                "given_name",
                "Bad\u0000Given"));

    var result = OidcClaimsValidator.validateAndExtract(ctrlNames, "n1");

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "alice")));
  }

  @Test
  void validateAndExtract_oversizedDisplayName_capsAtMaxLength() {
    var longName =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "nonce",
                "n1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                "N".repeat(250)));

    var result = OidcClaimsValidator.validateAndExtract(longName, "n1");

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "N".repeat(200))));
  }

  @Test
  void validateAndExtract_surrogatePairCrossingMaxLength_stepsBackWithoutSplitting() {
    var emoji = Character.toString(0x1F600);
    var nameWithSplitEmoji = "A".repeat(199) + emoji + "Z";
    var jwt =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "nonce",
                "n1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                nameWithSplitEmoji));

    var result = OidcClaimsValidator.validateAndExtract(jwt, "n1");

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("s1", "alice@example.com", "A".repeat(199))));
  }

  @Test
  void validateAndExtract_surrogatePairEndingAtMaxLength_preservesCompletePair() {
    var emoji = Character.toString(0x1F600);
    var nameWithCompleteEmoji = "A".repeat(198) + emoji + "Z";
    var jwt =
        buildJwt(
            Map.of(
                "sub",
                "s1",
                "nonce",
                "n1",
                "email",
                "alice@example.com",
                "email_verified",
                true,
                "name",
                nameWithCompleteEmoji));

    var result = OidcClaimsValidator.validateAndExtract(jwt, "n1");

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
