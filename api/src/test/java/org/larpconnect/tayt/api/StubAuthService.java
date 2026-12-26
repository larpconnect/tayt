package org.larpconnect.tayt.api;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;

final class StubAuthService implements AuthService {
  private static final String UNCONFIGURED_DETAIL = "Google OIDC is unconfigured.";

  @Override
  public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
    return new SessionLookupResult.Unauthenticated(false, false);
  }

  @Override
  public LoginStartResult initiateGoogleLogin() {
    return new LoginStartResult.Unavailable(UNCONFIGURED_DETAIL);
  }

  @Override
  public CallbackResult completeGoogleCallback(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription) {
    return new CallbackResult.Unavailable(UNCONFIGURED_DETAIL, false);
  }

  @Override
  public void logout(@Nullable String rawSessionToken) {}
}
