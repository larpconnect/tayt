package org.larpconnect.tayt.database.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

final class AuthDatabaseSupportTest {
  private static final EntityId PROVIDER_ID =
      EntityId.parse("01a2aa7f-5000-7000-8000-000000000001");
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000001");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440000");
  private static final Instant CREATED_AT = Instant.parse("2026-12-25T12:00:00Z");
  private static final Instant EXPIRES_AT = Instant.parse("2026-12-25T13:00:00Z");
  private static final SessionFactorGrant AUTH_CODE_FACTOR =
      new SessionFactorGrant("FACTOR_AUTHORIZATION_CODE", CREATED_AT);

  @Test
  void normalizeLowercaseKey_paddedAndBlankInputs_trimsLowercasesOrThrows() {
    assertThat(AuthDatabaseSupport.normalizeLowercaseKey("providerKey", "  GoOgLe  "))
        .isEqualTo("google");
    assertThatThrownBy(() -> AuthDatabaseSupport.normalizeLowercaseKey("providerKey", "   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("providerKey");
  }

  @Test
  void requireNonBlankTrimmed_paddedAndBlankInputs_trimsOrThrows() {
    assertThat(AuthDatabaseSupport.requireNonBlankTrimmed("displayName", "  Ada Lovelace "))
        .isEqualTo("Ada Lovelace");
    assertThatThrownBy(() -> AuthDatabaseSupport.requireNonBlankTrimmed("displayName", " \t "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
  }

  @Test
  void requireFactorNameAndUniqueFactors_validBoundaryAndInvalidInputs_validateProperly() {
    var exact100 = "F".repeat(100);
    assertThat(AuthDatabaseSupport.requireFactorName("factor", "  " + exact100 + "  "))
        .isEqualTo(exact100);
    assertThatThrownBy(() -> AuthDatabaseSupport.requireFactorName("factor", "   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("factor");
    assertThatThrownBy(() -> AuthDatabaseSupport.requireFactorName("factor", "F".repeat(101)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("100");

    AuthDatabaseSupport.requireUniqueFactors(ImmutableList.of());
    AuthDatabaseSupport.requireUniqueFactors(
        ImmutableList.of(AUTH_CODE_FACTOR, new SessionFactorGrant("FACTOR_WEBAUTHN", EXPIRES_AT)));
    assertThatThrownBy(() ->
            AuthDatabaseSupport.requireUniqueFactors(
                ImmutableList.of(
                    AUTH_CODE_FACTOR,
                    new SessionFactorGrant("FACTOR_AUTHORIZATION_CODE", EXPIRES_AT))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("duplicate");
  }

  @Test
  void requireSha256Hash_validAndWrongLengthInputs_copiesDefensivelyOrThrows() {
    var input = TokenDigests.sha256("sample-state");
    var copied = AuthDatabaseSupport.requireSha256Hash("stateHash", input);
    input[0] ^= 0x55;

    assertThat(copied).hasSize(32).isNotEqualTo(input);
    assertThatThrownBy(() -> AuthDatabaseSupport.requireSha256Hash("stateHash", new byte[31]))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(() -> AuthDatabaseSupport.requireSha256Hash("stateHash", new byte[33]))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
  }

  @Test
  void requireSha256Base64Url_validAndShortDigests_returnsNormalizedOrThrows() {
    var encoded = TokenDigests.sha256Base64Url("sample-session-token");

    assertThat(AuthDatabaseSupport.requireSha256Base64Url("sessionTokenHash", " " + encoded + " "))
        .isEqualTo(encoded);
    assertThatThrownBy(() ->
            AuthDatabaseSupport.requireSha256Base64Url(
                "sessionTokenHash", TokenDigests.encodeBase64Url(new byte[16])))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
  }

  @Test
  void requireExpiryAfterCreated_afterEqualOrEarlier_acceptsOrThrows() {
    AuthDatabaseSupport.requireExpiryAfterCreated(CREATED_AT, EXPIRES_AT);

    assertThatThrownBy(() -> AuthDatabaseSupport.requireExpiryAfterCreated(CREATED_AT, CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("strictly after");
    assertThatThrownBy(() ->
            AuthDatabaseSupport.requireExpiryAfterCreated(CREATED_AT, CREATED_AT.minusSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("strictly after");
  }

  @Test
  void utcConversionAndRowCounts_instantAndCounts_convertsAndChecksThreshold() {
    assertThat(AuthDatabaseSupport.toUtcOffsetDateTime(CREATED_AT))
        .isEqualTo(OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC));
    assertThat(AuthDatabaseSupport.hasDeletedRows(0)).isFalse();
    assertThat(AuthDatabaseSupport.hasDeletedRows(1)).isTrue();
  }

  @Test
  void requirePositiveBatchSize_positiveZeroOrNegative_acceptsOrThrows() {
    assertThat(AuthDatabaseSupport.requirePositiveBatchSize(1)).isEqualTo(1);
    assertThat(AuthDatabaseSupport.requirePositiveBatchSize(500)).isEqualTo(500);
    assertThatThrownBy(() -> AuthDatabaseSupport.requirePositiveBatchSize(0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("batchSize");
    assertThatThrownBy(() -> AuthDatabaseSupport.requirePositiveBatchSize(-5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("batchSize");
  }

  @Test
  void routeProviderLookup_missingMatchingOrDifferentIssuer_routesCorrectly() {
    var existing =
        new OauthProviderRecord(
            PROVIDER_ID, "Google", "https://accounts.google.com", "Google", true);
    var updated = existing.withIssuerUri("http://oidc-stub:8080");
    assertThat(updated.issuerUri()).isEqualTo("http://oidc-stub:8080");
    assertThat(updated.id()).isEqualTo(PROVIDER_ID);

    assertThat(
            AuthDatabaseSupport.routeProviderLookup(
                Optional.empty(),
                "https://accounts.google.com",
                OauthProviderResolution.Resolved::new))
        .isEqualTo(new OauthProviderResolution.Unavailable());
    assertThat(
            AuthDatabaseSupport.routeProviderLookup(
                Optional.of(existing),
                "https://accounts.google.com",
                provider -> new OauthProviderResolution.Unavailable()))
        .isEqualTo(new OauthProviderResolution.Resolved(existing));
    assertThat(
            AuthDatabaseSupport.routeProviderLookup(
                Optional.of(existing),
                "http://oidc-stub:8080",
                provider ->
                    new OauthProviderResolution.Resolved(
                        provider.withIssuerUri("http://oidc-stub:8080"))))
        .isEqualTo(new OauthProviderResolution.Resolved(updated));
  }

  @Test
  void routeUnboundIssuerUpdateAndReread_allOutcomes_disambiguatesCorrectly() {
    var existing =
        new OauthProviderRecord(
            PROVIDER_ID, "Google", "https://accounts.google.com", "Google", true);
    var updated = existing.withIssuerUri("http://oidc-stub:8080");

    assertThat(
            AuthDatabaseSupport.routeUnboundIssuerUpdate(
                existing, "http://oidc-stub:8080", 1, OauthProviderResolution.Unavailable::new))
        .isEqualTo(new OauthProviderResolution.Resolved(updated));
    assertThat(
            AuthDatabaseSupport.routeUnboundIssuerUpdate(
                existing, "http://oidc-stub:8080", 0, OauthProviderResolution.Unavailable::new))
        .isEqualTo(new OauthProviderResolution.Unavailable());

    assertThat(AuthDatabaseSupport.resolveRereadProvider(Optional.empty(), "http://oidc-stub:8080"))
        .isEqualTo(new OauthProviderResolution.Unavailable());
    assertThat(
            AuthDatabaseSupport.resolveRereadProvider(
                Optional.of(updated), "http://oidc-stub:8080"))
        .isEqualTo(new OauthProviderResolution.Resolved(updated));
    assertThat(
            AuthDatabaseSupport.resolveRereadProvider(
                Optional.of(existing), "http://oidc-stub:8080"))
        .isEqualTo(
            new OauthProviderResolution.IssuerMismatch(
                "https://accounts.google.com", "http://oidc-stub:8080"));
  }

  @Test
  void routingHelpers_provisioningBranches_routeWithoutIo() {
    var identityIds = new AuthDatabaseSupport.UserIdentityIds(USER_ID, PUBLIC_USER_ID);
    assertThat(
            AuthDatabaseSupport.routeIdentityLookup(
                Optional.of(identityIds),
                ids ->
                    new OidcProvisionOutcome.Provisioned(ids.userId(), ids.publicUserId(), false),
                OidcProvisionOutcome.EmailAlreadyRegistered::new))
        .isEqualTo(new OidcProvisionOutcome.Provisioned(USER_ID, PUBLIC_USER_ID, false));
    assertThat(
            AuthDatabaseSupport.routeIdentityLookup(
                Optional.empty(),
                ids ->
                    new OidcProvisionOutcome.Provisioned(ids.userId(), ids.publicUserId(), false),
                OidcProvisionOutcome.EmailAlreadyRegistered::new))
        .isEqualTo(new OidcProvisionOutcome.EmailAlreadyRegistered());

    assertThat(
            AuthDatabaseSupport.routeEmailAvailability(
                true, () -> new OidcProvisionOutcome.Provisioned(USER_ID, PUBLIC_USER_ID, false)))
        .isEqualTo(new OidcProvisionOutcome.EmailAlreadyRegistered());
    assertThat(
            AuthDatabaseSupport.routeEmailAvailability(
                false, () -> new OidcProvisionOutcome.Provisioned(USER_ID, PUBLIC_USER_ID, false)))
        .isEqualTo(new OidcProvisionOutcome.Provisioned(USER_ID, PUBLIC_USER_ID, false));

    var bootstrapCalls = new AtomicInteger();
    assertThat(
            AuthDatabaseSupport.routeInstanceAdminBootstrapGrant(
                false, () -> bootstrapCalls.incrementAndGet() > 0))
        .isFalse();
    assertThat(bootstrapCalls.get()).isZero();
    assertThat(
            AuthDatabaseSupport.routeInstanceAdminBootstrapGrant(
                true, () -> bootstrapCalls.incrementAndGet() > 0))
        .isTrue();
    assertThat(bootstrapCalls.get()).isEqualTo(1);
    assertThat(AuthDatabaseSupport.routeInstanceAdminBootstrapGrant(true, () -> false)).isFalse();
  }

  @Test
  void assembleActiveSession_emptyZeroAndMultipleFactors_assemblesSessionRecord() {
    var passkeyFactor = new SessionFactorGrant("FACTOR_WEBAUTHN", CREATED_AT.plusSeconds(30));
    var withoutFactor =
        new AuthDatabaseSupport.ActiveSessionJoinedRow(
            USER_ID, PUBLIC_USER_ID, CREATED_AT, EXPIRES_AT, null, null);
    var firstFactor =
        new AuthDatabaseSupport.ActiveSessionJoinedRow(
            USER_ID,
            PUBLIC_USER_ID,
            CREATED_AT,
            EXPIRES_AT,
            AUTH_CODE_FACTOR.factor(),
            AUTH_CODE_FACTOR.issuedAt());
    var secondFactor =
        new AuthDatabaseSupport.ActiveSessionJoinedRow(
            USER_ID,
            PUBLIC_USER_ID,
            CREATED_AT,
            EXPIRES_AT,
            passkeyFactor.factor(),
            passkeyFactor.issuedAt());

    assertThat(AuthDatabaseSupport.assembleActiveSession(ImmutableList.of())).isEmpty();
    assertThat(AuthDatabaseSupport.assembleActiveSession(ImmutableList.of(withoutFactor)))
        .contains(
            new UserSessionRecord(
                USER_ID, PUBLIC_USER_ID, CREATED_AT, EXPIRES_AT, ImmutableList.of()));
    assertThat(
            AuthDatabaseSupport.assembleActiveSession(ImmutableList.of(firstFactor, secondFactor)))
        .contains(
            new UserSessionRecord(
                USER_ID,
                PUBLIC_USER_ID,
                CREATED_AT,
                EXPIRES_AT,
                ImmutableList.of(AUTH_CODE_FACTOR, passkeyFactor)));
  }

  @Test
  void routeProfilePresent_presentAndEmpty_routesWithoutIo() {
    var profile =
        new UserProfileRecord(
            USER_ID, PUBLIC_USER_ID, "Ada", Optional.empty(), Optional.empty(), CREATED_AT);

    assertThat(
            AuthDatabaseSupport.routeProfilePresent(
                Optional.of(profile), found -> Optional.of(found.displayName())))
        .contains("Ada");
    assertThat(
            AuthDatabaseSupport.routeProfilePresent(
                Optional.empty(), found -> Optional.of(found.displayName())))
        .isEmpty();
  }

  @Test
  void combineOnboardingCompletion_presentAndEmptyCompleteTime_combinesOrReturnsEmpty() {
    var profile =
        new UserProfileRecord(
            USER_ID, PUBLIC_USER_ID, "Ada", Optional.empty(), Optional.empty(), CREATED_AT);

    assertThat(AuthDatabaseSupport.combineOnboardingCompletion(profile, Optional.of(CREATED_AT)))
        .contains(new OnboardingCompletionRecord(profile, CREATED_AT));
    assertThat(AuthDatabaseSupport.combineOnboardingCompletion(profile, Optional.empty()))
        .isEmpty();
  }

  @Test
  void retryOnceOnDuplicateKey_singleRepeatedOrOtherFailure_retriesOnceOrPropagates() {
    var noConflictCallbacks = new AtomicInteger();
    assertThat(
            AuthDatabaseSupport.retryOnceOnDuplicateKey(
                () -> "first-pass", conflict -> noConflictCallbacks.incrementAndGet()))
        .isEqualTo("first-pass");
    assertThat(noConflictCallbacks.get()).isZero();

    var singleConflictAttempts = new AtomicInteger();
    var capturedConflict = new AtomicReference<DuplicateKeyException>();
    var recovered =
        AuthDatabaseSupport.retryOnceOnDuplicateKey(
            () -> {
              if (singleConflictAttempts.incrementAndGet() == 1) {
                throw new DuplicateKeyException("first race");
              }
              return "resolved";
            },
            capturedConflict::set);
    assertThat(recovered).isEqualTo("resolved");
    assertThat(singleConflictAttempts.get()).isEqualTo(2);
    assertThat(capturedConflict.get()).hasMessage("first race");

    var doubleConflictAttempts = new AtomicInteger();
    assertThatThrownBy(() ->
            AuthDatabaseSupport.retryOnceOnDuplicateKey(
                () -> {
                  throw new DuplicateKeyException(
                      "conflict-" + doubleConflictAttempts.incrementAndGet());
                },
                conflict -> {}))
        .isInstanceOf(DuplicateKeyException.class)
        .hasMessage("conflict-2");
    assertThat(doubleConflictAttempts.get()).isEqualTo(2);

    var nonDuplicateAttempts = new AtomicInteger();
    assertThatThrownBy(() ->
            AuthDatabaseSupport.retryOnceOnDuplicateKey(
                () -> {
                  nonDuplicateAttempts.incrementAndGet();
                  throw new DataIntegrityViolationException("fk violation");
                },
                conflict -> {}))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessage("fk violation");
    assertThat(nonDuplicateAttempts.get()).isEqualTo(1);
  }

  @Test
  void authRecords_validAndInvalidInputs_normalizeValidateAndRedactSecrets() {
    var provider =
        new OauthProviderRecord(
            PROVIDER_ID, "  Google ", " https://accounts.google.com ", " Google ", true);
    assertThat(provider.providerKey()).isEqualTo("google");
    assertThat(provider.issuerUri()).isEqualTo("https://accounts.google.com");
    assertThat(provider.displayName()).isEqualTo("Google");

    var authRequest =
        new OauthAuthorizationRequestRecord(
            PROVIDER_ID,
            "nonce-secret-123",
            "pkce-verifier-secret-456",
            "http://localhost:8080/api/auth/callback/google",
            EXPIRES_AT);
    assertThat(authRequest.toString())
        .doesNotContain("nonce-secret-123")
        .doesNotContain("pkce-verifier-secret-456")
        .contains("[REDACTED]");

    var trimmedFactor = new SessionFactorGrant("  FACTOR_AUTHORIZATION_CODE  ", CREATED_AT);
    assertThat(trimmedFactor.factor()).isEqualTo("FACTOR_AUTHORIZATION_CODE");

    var session =
        new UserSessionRecord(
            USER_ID, PUBLIC_USER_ID, CREATED_AT, EXPIRES_AT, ImmutableList.of(AUTH_CODE_FACTOR));
    assertThat(session.userId()).isEqualTo(USER_ID);
    assertThat(session.publicUserId()).isEqualTo(PUBLIC_USER_ID);
    assertThat(session.factors()).containsExactly(AUTH_CODE_FACTOR);
    assertThatThrownBy(() ->
            new UserSessionRecord(
                USER_ID, PUBLIC_USER_ID, CREATED_AT, CREATED_AT, ImmutableList.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void oidcProvisionRequest_defaultAndBootstrapFlags_normalizeAndRedactSecrets() {
    var rawHash = TokenDigests.sha256("raw-cookie-token");
    var provisionRequest =
        OidcProvisionRequest.create(
            PROVIDER_ID,
            "  google-sub-42  ",
            "  Ada@Example.COM  ",
            "  Ada Lovelace  ",
            rawHash,
            CREATED_AT,
            EXPIRES_AT,
            ImmutableList.of(AUTH_CODE_FACTOR));
    assertThat(provisionRequest.subject()).isEqualTo("google-sub-42");
    assertThat(provisionRequest.email()).isEqualTo("ada@example.com");
    assertThat(provisionRequest.displayName()).isEqualTo("Ada Lovelace");
    assertThat(provisionRequest.sessionTokenHashBytes()).isEqualTo(rawHash);
    assertThat(provisionRequest.factors()).containsExactly(AUTH_CODE_FACTOR);
    assertThat(provisionRequest.grantInstanceAdminIfVerifiedEmailMatches()).isFalse();
    assertThat(provisionRequest.toString())
        .doesNotContain(provisionRequest.sessionTokenHashBase64Url())
        .contains("[REDACTED]")
        .contains("grantInstanceAdminIfVerifiedEmailMatches=false");

    var bootstrapRequest =
        OidcProvisionRequest.create(
            PROVIDER_ID,
            "google-sub-42",
            "  Founder@Example.ORG  ",
            "Ada Lovelace",
            rawHash,
            CREATED_AT,
            EXPIRES_AT,
            ImmutableList.of(AUTH_CODE_FACTOR),
            true);
    assertThat(bootstrapRequest.email()).isEqualTo("founder@example.org");
    assertThat(bootstrapRequest.grantInstanceAdminIfVerifiedEmailMatches()).isTrue();
    assertThat(bootstrapRequest.toString())
        .doesNotContain(bootstrapRequest.sessionTokenHashBase64Url())
        .contains("grantInstanceAdminIfVerifiedEmailMatches=true");
  }

  @Test
  void normalizeEmail_controlCharInvalidSyntaxAndNbsp_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> AuthDatabaseSupport.normalizeEmail("email", "bad\n@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(() -> AuthDatabaseSupport.normalizeEmail("email", "not-an-email"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("email");
    assertThatThrownBy(() -> AuthDatabaseSupport.normalizeEmail("email", "ada@example.com\u00A0"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("email");
  }
}
