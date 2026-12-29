package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/** Sealed outcome of atomic OIDC user resolution/provisioning and session creation (TX 2). */
@Immutable
public sealed interface OidcProvisionOutcome
    permits OidcProvisionOutcome.Provisioned, OidcProvisionOutcome.EmailAlreadyRegistered {

  /**
   * Existing identity was resolved or a new User was created along with a fresh browser session.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param publicUserId external UUIDv4 identifier of the authenticated User
   * @param instanceAdminGranted {@code true} when TX 2 inserted a new {@code
   *     tayt_admin.instance_admins} row for {@code userId}, {@code false} otherwise
   */
  @Immutable
  record Provisioned(UserId userId, PublicUserId publicUserId, boolean instanceAdminGranted)
      implements OidcProvisionOutcome {}

  /**
   * Unseen {@code (provider_id, subject)} presented an email already registered in {@code
   * tayt_user.user_emails}; no account linking or session creation occurred.
   */
  @Immutable
  record EmailAlreadyRegistered() implements OidcProvisionOutcome {}
}
