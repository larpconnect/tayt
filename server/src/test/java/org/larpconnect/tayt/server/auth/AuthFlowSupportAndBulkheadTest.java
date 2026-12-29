package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;

final class AuthFlowSupportAndBulkheadTest {
  @Test
  void validateCallbackParameters_duplicatesBoundsErrorsCookieAndValid_classifiesOutcomes() {
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                new String[] {"a", "b"}, new String[] {"s"}, null, null, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                new String[] {"a"}, new String[] {"s1", "s2"}, null, null, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                null, null, new String[] {"e1", "e2"}, null, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                null, null, null, new String[] {"d1", "d2"}, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                new String[] {"a".repeat(2049)}, new String[] {"s"}, null, null, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                null, new String[] {"st"}, new String[] {"access_denied"}, null, "bind"))
        .isEqualTo(new AuthFlowSupport.CallbackValidation.UpstreamError("st"));
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                null, new String[] {"st"}, null, new String[] {"desc"}, "bind"))
        .isInstanceOf(AuthFlowSupport.CallbackValidation.InvalidParams.class);
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                new String[] {"code"}, new String[] {"state"}, null, null, " "))
        .isEqualTo(new AuthFlowSupport.CallbackValidation.MissingCookie());
    assertThat(
            AuthFlowSupport.validateCallbackParameters(
                new String[] {"code"}, new String[] {"state"}, null, null, "bind"))
        .isEqualTo(new AuthFlowSupport.CallbackValidation.Valid());
  }

  @Test
  void adminAuthBulkhead_allSevenMethods_delegateToRepository() {
    var delegate = mock(AdminAuthRepository.class);
    var bulkhead = AdminAuthBulkhead.create(delegate);
    var uuidGen = UuidGenerator.system();
    var userId = uuidGen.nextUserId();
    var now = Instant.parse("2026-12-27T12:00:00Z");
    var hash = new byte[32];
    var provisionReq = mock(OidcProvisionRequest.class);
    var updateCmd = mock(ProfileUpdateCommand.class);

    when(delegate.resolveEnabledProviderForIssuer("google", "https://issuer"))
        .thenReturn(new OauthProviderResolution.Unavailable());
    when(delegate.consumeAuthorizationRequest(hash, hash, now)).thenReturn(Optional.empty());
    when(delegate.provisionOrResolveOidcUserAndCreateSession(provisionReq))
        .thenReturn(new OidcProvisionOutcome.EmailAlreadyRegistered());
    when(delegate.findActiveSession(hash, now)).thenReturn(Optional.empty());
    when(delegate.deleteSession(hash)).thenReturn(true);
    when(delegate.completeOnboarding(userId, updateCmd, now)).thenReturn(Optional.empty());

    assertThat(bulkhead.resolveEnabledProviderForIssuer("google", "https://issuer"))
        .isEqualTo(new OauthProviderResolution.Unavailable());
    var providerId = uuidGen.nextEntityId();
    bulkhead.saveAuthorizationRequest(hash, hash, providerId, "n", "v", "r", now, now);
    assertThat(bulkhead.consumeAuthorizationRequest(hash, hash, now)).isEmpty();
    assertThat(bulkhead.provisionOrResolveOidcUserAndCreateSession(provisionReq))
        .isEqualTo(new OidcProvisionOutcome.EmailAlreadyRegistered());
    assertThat(bulkhead.findActiveSession(hash, now)).isEmpty();
    assertThat(bulkhead.deleteSession(hash)).isTrue();
    assertThat(bulkhead.completeOnboarding(userId, updateCmd, now)).isEmpty();
    assertThat(bulkhead.execute(() -> "executed")).isEqualTo("executed");

    verify(delegate).saveAuthorizationRequest(hash, hash, providerId, "n", "v", "r", now, now);
  }
}
