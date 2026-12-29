package org.larpconnect.tayt.server.security;

import com.google.common.collect.ImmutableList;
import java.time.Clock;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.SessionFactorGrant;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.IdTokenVerificationResult;
import org.larpconnect.tayt.server.auth.OidcClaimsValidator;
import org.larpconnect.tayt.server.auth.VerifiedOidcIdentity;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Custom {@link OAuth2UserService} validating identity claims ({@code sub}, {@code email}, strict
 * boolean {@code email_verified = true}) on the signature- and nonce-verified {@link OidcIdToken},
 * executing TX 2 atomic user provisioning plus {@code tayt_admin.user_sessions}, {@code
 * tayt_admin.user_session_factors}, and matching {@code tayt_admin.instance_admins} bootstrap
 * reconciliation inside a single bulkhead permit and transaction, and stamping {@link
 * FactorGrantedAuthority#AUTHORIZATION_CODE_AUTHORITY} explicitly (guarding against {@code
 * spring-security#19140}).
 */
final class TaytOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {
  private static final String EMAIL_CONFLICT_DETAIL =
      "An account with this email address already exists";

  private final Logger logger = LoggerFactory.getLogger(TaytOidcUserService.class);
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final AuthHttpSettings authHttpSettings;
  private final AdminBootstrapSettings adminBootstrapSettings;
  private final OpaqueTokenGenerator opaqueTokenGenerator;
  private final Clock clock;

  private TaytOidcUserService(
      AdminAuthBulkhead adminAuthBulkhead,
      AuthHttpSettings authHttpSettings,
      AdminBootstrapSettings adminBootstrapSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.authHttpSettings = authHttpSettings;
    this.adminBootstrapSettings = adminBootstrapSettings;
    this.opaqueTokenGenerator = opaqueTokenGenerator;
    this.clock = clock;
  }

  static TaytOidcUserService create(
      AdminAuthBulkhead adminAuthBulkhead,
      AuthHttpSettings authHttpSettings,
      AdminBootstrapSettings adminBootstrapSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock) {
    return new TaytOidcUserService(
        adminAuthBulkhead, authHttpSettings, adminBootstrapSettings, opaqueTokenGenerator, clock);
  }

  @Override
  public OidcUser loadUser(OidcUserRequest userRequest) {
    var idToken = userRequest.getIdToken();
    var providerId = extractProviderId(userRequest);
    var identity = verifyIdentityClaims(idToken);
    return provisionAndCreateUser(providerId, identity, idToken);
  }

  private TaytOidcUser provisionAndCreateUser(
      EntityId providerId, VerifiedOidcIdentity identity, OidcIdToken idToken) {
    var rawSessionToken = opaqueTokenGenerator.nextToken();
    var createdAt = clock.instant();
    var expiresAt = createdAt.plus(authHttpSettings.sessionTtl());
    var factorGrant =
        new SessionFactorGrant(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, createdAt);
    var factorGrants = ImmutableList.of(factorGrant);
    var request =
        OidcProvisionRequest.create(
            providerId,
            identity.subject(),
            identity.email(),
            identity.displayName(),
            TokenDigests.sha256(rawSessionToken),
            createdAt,
            expiresAt,
            factorGrants,
            adminBootstrapSettings.matchesEmail(identity.email()));
    var outcome = adminAuthBulkhead.provisionOrResolveOidcUserAndCreateSession(request);
    return switch (outcome) {
      case OidcProvisionOutcome.Provisioned(
              var userId,
              var publicUserId,
              var instanceAdminGranted) -> {
        logBootstrapLoginGrant(publicUserId, instanceAdminGranted);
        var principal = new TaytAuthenticatedPrincipal(userId, publicUserId);
        var authorities = DatabaseSecurityContextRepository.buildAuthorities(factorGrants);
        yield TaytOidcUser.create(principal, rawSessionToken, authorities, idToken);
      }
      case OidcProvisionOutcome.EmailAlreadyRegistered ignored ->
          throw TaytOauth2ProblemException.conflict(EMAIL_CONFLICT_DETAIL);
    };
  }

  private void logBootstrapLoginGrant(PublicUserId publicUserId, boolean granted) {
    if (granted) {
      logger.info("event=admin.bootstrap.login_granted user_public_id={}", publicUserId.value());
    }
  }

  private static VerifiedOidcIdentity verifyIdentityClaims(OidcIdToken idToken) {
    return switch (OidcClaimsValidator.extractVerifiedIdentity(idToken)) {
      case IdTokenVerificationResult.Verified(var identity) -> identity;
      case IdTokenVerificationResult.Rejected(var reason) ->
          throw TaytOauth2ProblemException.unauthorized(reason);
      case IdTokenVerificationResult.Unavailable(var detail) ->
          throw TaytOauth2ProblemException.serviceUnavailable(detail);
    };
  }

  private static EntityId extractProviderId(OidcUserRequest userRequest) {
    var metadata =
        userRequest.getClientRegistration().getProviderDetails().getConfigurationMetadata();
    var rawProviderId = metadata.get(LazyGoogleClientRegistrationRepository.METADATA_PROVIDER_ID);
    if (rawProviderId instanceof EntityId providerId) {
      return providerId;
    }
    throw TaytOauth2ProblemException.serviceUnavailable(
        "Google sign-in provider configuration is unavailable");
  }
}
