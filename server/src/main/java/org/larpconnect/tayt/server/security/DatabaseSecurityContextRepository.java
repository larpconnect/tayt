package org.larpconnect.tayt.server.security;

import com.google.common.collect.ImmutableList;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.database.auth.SessionFactorGrant;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.DeferredSecurityContext;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * Stateless {@link SecurityContextRepository} resolving {@code tayt_session} cookies via SHA-256
 * lookups against {@code tayt_admin.user_sessions} and {@code tayt_admin.user_session_factors}
 * without creating a Servlet {@code HttpSession}.
 *
 * <p>Reconstructs {@link TaytAuthenticatedPrincipal} ({@code UserId} + {@code PublicUserId}),
 * {@code ROLE_USER}, and each persisted {@link FactorGrantedAuthority} with its original {@code
 * issued_at} timestamp.
 */
final class DatabaseSecurityContextRepository implements SecurityContextRepository {
  static final String ROLE_USER = "ROLE_USER";

  private final AdminAuthBulkhead adminAuthBulkhead;
  private final SessionCookieSupport cookieSupport;
  private final Clock clock;

  private DatabaseSecurityContextRepository(
      AdminAuthBulkhead adminAuthBulkhead, SessionCookieSupport cookieSupport, Clock clock) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.cookieSupport = cookieSupport;
    this.clock = clock;
  }

  static DatabaseSecurityContextRepository create(
      AdminAuthBulkhead adminAuthBulkhead, SessionCookieSupport cookieSupport, Clock clock) {
    return new DatabaseSecurityContextRepository(adminAuthBulkhead, cookieSupport, clock);
  }

  @Override
  // Required by SecurityContextRepository interface contract alongside loadDeferredContext.
  @SuppressWarnings("deprecation")
  public SecurityContext loadContext(HttpRequestResponseHolder requestResponseHolder) {
    return resolveSecurityContext(requestResponseHolder.getRequest());
  }

  @Override
  public DeferredSecurityContext loadDeferredContext(HttpServletRequest request) {
    return MemoizedDeferredSecurityContext.create(() -> resolveSecurityContext(request));
  }

  @Override
  public void saveContext(
      SecurityContext context, HttpServletRequest request, HttpServletResponse response) {
    // Sessions and FactorGrantedAuthority rows are persisted atomically during authentication
    // ceremonies (TX 2) and never written into Servlet HttpSession state.
  }

  @Override
  public boolean containsContext(HttpServletRequest request) {
    var rawToken = extractRawSessionToken(request);
    return rawToken != null && !rawToken.isBlank();
  }

  private SecurityContext resolveSecurityContext(HttpServletRequest request) {
    var rawToken = extractRawSessionToken(request);
    if (rawToken == null || rawToken.isBlank()) {
      return SecurityContextHolder.createEmptyContext();
    }
    var session =
        adminAuthBulkhead.findActiveSession(TokenDigests.sha256(rawToken), clock.instant());
    return toSecurityContext(session);
  }

  private @Nullable String extractRawSessionToken(HttpServletRequest request) {
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    return cookieSupport.extractSessionToken(cookieHeaders);
  }

  static SecurityContext toSecurityContext(Optional<UserSessionRecord> session) {
    var context = SecurityContextHolder.createEmptyContext();
    if (session.isPresent()) {
      context.setAuthentication(toAuthentication(session.orElseThrow()));
    }
    return context;
  }

  static Authentication toAuthentication(UserSessionRecord record) {
    var principal = new TaytAuthenticatedPrincipal(record.userId(), record.publicUserId());
    var authorities = buildAuthorities(record.factors());
    return createAuthentication(principal, authorities);
  }

  private static Authentication createAuthentication(
      TaytAuthenticatedPrincipal principal, ImmutableList<GrantedAuthority> authorities) {
    return new PreAuthenticatedAuthenticationToken(principal, null, authorities);
  }

  static ImmutableList<GrantedAuthority> buildAuthorities(
      ImmutableList<SessionFactorGrant> factors) {
    var builder = ImmutableList.<GrantedAuthority>builder();
    builder.add(createRoleAuthority());
    for (var grant : factors) {
      builder.add(buildFactorAuthority(grant));
    }
    return builder.build();
  }

  private static SimpleGrantedAuthority createRoleAuthority() {
    return new SimpleGrantedAuthority(ROLE_USER);
  }

  private static FactorGrantedAuthority buildFactorAuthority(SessionFactorGrant grant) {
    return FactorGrantedAuthority.withAuthority(grant.factor()).issuedAt(grant.issuedAt()).build();
  }

  private static final class MemoizedDeferredSecurityContext implements DeferredSecurityContext {
    private final Supplier<SecurityContext> loader;
    private @Nullable SecurityContext resolved;
    private @Nullable RuntimeException failure;

    private MemoizedDeferredSecurityContext(Supplier<SecurityContext> loader) {
      this.loader = loader;
    }

    private static MemoizedDeferredSecurityContext create(Supplier<SecurityContext> loader) {
      return new MemoizedDeferredSecurityContext(loader);
    }

    @Override
    public SecurityContext get() {
      if (failure != null) {
        throw failure;
      }
      if (resolved == null) {
        try {
          resolved = loader.get();
        } catch (RuntimeException ex) {
          failure = ex;
          throw ex;
        }
      }
      return resolved;
    }

    @Override
    public boolean isGenerated() {
      return get().getAuthentication() == null;
    }
  }
}
