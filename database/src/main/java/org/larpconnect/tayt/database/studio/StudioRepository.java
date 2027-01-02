package org.larpconnect.tayt.database.studio;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Schema-qualified repository executing atomic {@code @AdminDatabase} Studio creation with
 * serialized per-User ownership quota locking, and {@code @Primary} {@code tayt_user} RLS Studio
 * directory listing and lookup by UUIDv4 {@code public_id} or non-UUID {@code alias}.
 */
public interface StudioRepository {
  /**
   * Creates the default {@link StudioRepository} backed by administration and userland {@link
   * JdbcClient} and transaction runner beans.
   *
   * @param adminJdbcClient {@code tayt_admin} {@link JdbcClient}
   * @param adminTransactionRunner {@code tayt_admin} transaction runner
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param userRlsTransactionRunner {@code tayt_user} RLS transaction runner
   * @return configured {@link StudioRepository}
   */
  static StudioRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return DefaultStudioRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Atomically creates a Studio inside a single {@code @AdminDatabase} transaction after locking
   * the acting User row ({@code SELECT id FROM tayt_user.users WHERE id = :actorUserId FOR NO KEY
   * UPDATE}) and checking Instance Admin and onboarding completion status. When {@code
   * inviteTokenHashBase64Url} is present, locks {@code tayt_admin.studio_invites} ({@code FOR NO
   * KEY UPDATE}), validates unredeemed/unrevoked/unexpired/email-restriction state, bypasses
   * registration mode and quota limits, claims {@code tayt_admin.reserved_studio_aliases}, and
   * inserts {@code tayt_admin.studio_invite_redemptions} atomically alongside {@code
   * tayt_user.studios}, optional {@code tayt_user.studio_descriptions}, and {@code
   * tayt_user.studio_admins}. Rolls back the entire transaction on duplicate alias conflicts across
   * active Studios or {@code PENDING} requests without leaking SQL details or consuming any
   * submitted invite.
   *
   * @param command immutable validated Studio creation command
   * @return sealed {@link CreateStudioOutcome} describing success or policy/conflict rejection
   */
  CreateStudioOutcome createStudio(CreateStudioCommand command);

  /**
   * Lists visible Studios under {@code @Primary} {@code tayt_user} Row-Level Security ordered
   * deterministically by {@code (created_at ASC, public_id ASC)} with opaque Base64URL keyset
   * pagination that never encodes internal UUIDv7 {@code studios.id} values.
   *
   * @param viewerUserId internal UUIDv7 identifier of the authenticated viewer
   * @param mineOnly when {@code true}, returns only Studios where the viewer is a Studio Admin
   * @param pageSize requested page size in the inclusive range {@code 1..100}
   * @param pageToken optional opaque Base64URL cursor token from a prior page ({@code null} or
   *     empty starts from the first page)
   * @return {@link StudioPageResult.Page} or {@link StudioPageResult.InvalidPageToken}
   */
  StudioPageResult listStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, @Nullable String pageToken);

  /**
   * Resolves a single Studio by external UUIDv4 {@code public_id} under {@code @Primary} {@code
   * tayt_user} Row-Level Security, projecting {@code viewerIsStudioAdmin} from own-row {@code
   * tayt_user.studio_admins}.
   *
   * @param viewerUserId internal UUIDv7 identifier of the authenticated viewer
   * @param publicId external UUIDv4 public Studio identifier
   * @return matching {@link StudioRecord}, or empty when absent
   */
  Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId);

  /**
   * Resolves a single Studio by validated non-UUID {@code [a-z]} kebab-case {@code alias} under
   * {@code @Primary} {@code tayt_user} Row-Level Security, projecting {@code viewerIsStudioAdmin}
   * from own-row {@code tayt_user.studio_admins}.
   *
   * @param viewerUserId internal UUIDv7 identifier of the authenticated viewer
   * @param alias validated Studio alias
   * @return matching {@link StudioRecord}, or empty when absent
   */
  Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias);
}
