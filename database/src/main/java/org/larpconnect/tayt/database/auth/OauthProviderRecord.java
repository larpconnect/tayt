package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Immutable projection of a configured OIDC provider row in {@code tayt_admin.oauth_providers}.
 *
 * @param id internal UUIDv7 provider primary key
 * @param providerKey normalized lowercase provider key (for example, {@code google})
 * @param issuerUri configured OIDC issuer URI
 * @param displayName human-readable provider display name
 * @param enabled whether login with this provider is enabled
 */
@Immutable
public record OauthProviderRecord(
    EntityId id, String providerKey, String issuerUri, String displayName, boolean enabled) {
  /** Normalizes and validates non-blank provider metadata. */
  public OauthProviderRecord {
    providerKey = AuthDatabaseSupport.normalizeLowercaseKey("providerKey", providerKey);
    issuerUri = AuthDatabaseSupport.requireNonBlankTrimmed("issuerUri", issuerUri);
    displayName = AuthDatabaseSupport.requireNonBlankTrimmed("displayName", displayName);
  }

  /** Returns a copy of this record with {@code issuerUri} replaced and validated. */
  public OauthProviderRecord withIssuerUri(String newIssuerUri) {
    return new OauthProviderRecord(id, providerKey, newIssuerUri, displayName, enabled);
  }
}
