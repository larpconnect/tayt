package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRepositoryQueryTest {
  private static final UserId VIEWER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000070");
  private static final StudioId STUDIO_ID_1 =
      StudioId.parse("01960b6a-7e20-7c10-8000-000000000071");
  private static final StudioId STUDIO_ID_2 =
      StudioId.parse("01960b6a-7e20-7c10-8000-000000000072");
  private static final PublicStudioId PUBLIC_ID_1 =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440071");
  private static final PublicStudioId PUBLIC_ID_2 =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440072");
  private static final StudioAlias ALIAS_1 = StudioAlias.parse("emerald-troupe");
  private static final StudioAlias ALIAS_2 = StudioAlias.parse("raven-collective");
  private static final Instant CREATED_AT_1 = Instant.parse("2026-12-28T15:00:00Z");
  private static final Instant UPDATED_AT_1 = Instant.parse("2026-12-28T15:05:00Z");
  private static final Instant CREATED_AT_2 = Instant.parse("2026-12-28T16:00:00Z");

  private RecordingTransactionManager adminTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient adminJdbcClient = new RecordingJdbcClient(adminTxManager);
  private RecordingTransactionManager userTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient userJdbcClient = new RecordingJdbcClient(userTxManager);

  @BeforeEach
  void setUp() {
    adminTxManager = new RecordingTransactionManager();
    adminJdbcClient = new RecordingJdbcClient(adminTxManager);
    userTxManager = new RecordingTransactionManager();
    userJdbcClient = new RecordingJdbcClient(userTxManager);
  }

  @Test
  void listStudios_directoryAndMineWithCursor_usesRlsAndKeysetPagination() {
    var cursorToken = StudioPageCursor.encode(CREATED_AT_1, PUBLIC_ID_1);
    enqueueListStudioPages();
    var repository = createRepository();

    var page1 = repository.listStudios(VIEWER_ID, false, 1, null);
    var page2 = repository.listStudios(VIEWER_ID, false, 1, cursorToken);
    var minePage1 = repository.listStudios(VIEWER_ID, true, 10, "");
    var minePage2 = repository.listStudios(VIEWER_ID, true, 10, cursorToken);

    assertThat(page1)
        .isEqualTo(
            new StudioPageResult.Page(ImmutableList.of(emeraldRecord()), Optional.of(cursorToken)));
    assertThat(page2)
        .isEqualTo(new StudioPageResult.Page(ImmutableList.of(ravenRecord()), Optional.empty()));
    assertThat(minePage1)
        .isEqualTo(new StudioPageResult.Page(ImmutableList.of(emeraldRecord()), Optional.empty()));
    assertThat(minePage2)
        .isEqualTo(new StudioPageResult.Page(ImmutableList.of(), Optional.empty()));
    assertListSqlStatements();
  }

  private void enqueueListStudioPages() {
    userJdbcClient
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueQueryRows(List.of(emeraldRow(), ravenRow()))
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueQueryRows(List.of(ravenRow()))
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueQueryRows(List.of(emeraldRow()))
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueEmptyQuery();
  }

  private void assertListSqlStatements() {
    assertThat(adminTxManager.beginCount()).isZero();
    assertThat(userTxManager.commitCount()).isEqualTo(4);
    var statements = userJdbcClient.executedStatements();
    assertThat(statements).hasSize(8);
    assertThat(statements.get(1).sql())
        .contains("LEFT JOIN tayt_user.studio_admins sa")
        .contains("ORDER BY s.created_at ASC, s.public_id ASC")
        .doesNotContain("WHERE (s.created_at, s.public_id)");
    assertThat(statements.get(1).namedParams()).containsEntry("limit", 2);
    assertThat(statements.get(3).sql())
        .contains("LEFT JOIN tayt_user.studio_admins sa")
        .contains("WHERE (s.created_at, s.public_id) > (:cursorCreatedAt, :cursorPublicId)");
    assertThat(statements.get(3).namedParams())
        .containsEntry("cursorCreatedAt", OffsetDateTime.ofInstant(CREATED_AT_1, ZoneOffset.UTC))
        .containsEntry("cursorPublicId", PUBLIC_ID_1.value());
    assertThat(statements.get(5).sql())
        .contains("JOIN tayt_user.studio_admins sa")
        .doesNotContain("LEFT JOIN tayt_user.studio_admins");
    assertThat(statements.get(7).sql())
        .contains("JOIN tayt_user.studio_admins sa")
        .contains("WHERE (s.created_at, s.public_id) > (:cursorCreatedAt, :cursorPublicId)");
    assertThat(userJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void listStudios_invalidPageTokenOrPageSize_failsBeforeOpeningTransaction() {
    var repository = createRepository();

    assertThat(repository.listStudios(VIEWER_ID, false, 20, "malformed-token"))
        .isEqualTo(new StudioPageResult.InvalidPageToken());
    assertThatThrownBy(() -> repository.listStudios(VIEWER_ID, false, 0, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize");
    assertThat(userTxManager.beginCount()).isZero();
    assertThat(adminTxManager.beginCount()).isZero();
  }

  @Test
  void findStudioByPublicIdAndAlias_foundAndMissing_executesUnderUserRls() {
    userJdbcClient
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueQueryRow(emeraldRow())
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueEmptyQuery()
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueQueryRow(ravenRow())
        .enqueueScalar(VIEWER_ID.value().toString())
        .enqueueEmptyQuery();
    var repository = createRepository();

    assertThat(repository.findStudioByPublicId(VIEWER_ID, PUBLIC_ID_1)).contains(emeraldRecord());
    assertThat(repository.findStudioByPublicId(VIEWER_ID, PUBLIC_ID_2)).isEmpty();
    assertThat(repository.findStudioByAlias(VIEWER_ID, ALIAS_2)).contains(ravenRecord());
    assertThat(repository.findStudioByAlias(VIEWER_ID, ALIAS_1)).isEmpty();

    assertThat(adminTxManager.beginCount()).isZero();
    assertThat(userTxManager.commitCount()).isEqualTo(4);
    var statements = userJdbcClient.executedStatements();
    assertThat(statements.get(1).sql()).contains("WHERE s.public_id = :publicId");
    assertThat(statements.get(1).namedParams())
        .containsEntry("viewerUserId", VIEWER_ID.value())
        .containsEntry("publicId", PUBLIC_ID_1.value());
    assertThat(statements.get(5).sql()).contains("WHERE s.alias = :alias");
    assertThat(statements.get(5).namedParams())
        .containsEntry("viewerUserId", VIEWER_ID.value())
        .containsEntry("alias", "raven-collective");
    assertThat(userJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static StudioRecord emeraldRecord() {
    return new StudioRecord(
        STUDIO_ID_1,
        PUBLIC_ID_1,
        ALIAS_1,
        "Emerald Troupe",
        Optional.of("Parlor larps."),
        true,
        CREATED_AT_1,
        UPDATED_AT_1);
  }

  private static StudioRecord ravenRecord() {
    return new StudioRecord(
        STUDIO_ID_2,
        PUBLIC_ID_2,
        ALIAS_2,
        "Raven Collective",
        Optional.empty(),
        false,
        CREATED_AT_2,
        CREATED_AT_2);
  }

  private static ResultSet emeraldRow() {
    return studioRow(
        STUDIO_ID_1,
        PUBLIC_ID_1,
        ALIAS_1,
        "Emerald Troupe",
        "Parlor larps.",
        true,
        CREATED_AT_1,
        UPDATED_AT_1);
  }

  private static ResultSet ravenRow() {
    return studioRow(
        STUDIO_ID_2,
        PUBLIC_ID_2,
        ALIAS_2,
        "Raven Collective",
        null,
        false,
        CREATED_AT_2,
        CREATED_AT_2);
  }

  private StudioRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRepository.create(adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static ResultSet studioRow(
      StudioId id,
      PublicStudioId publicId,
      StudioAlias alias,
      String displayName,
      @Nullable String description,
      boolean viewerIsStudioAdmin,
      Instant createdAt,
      Instant updateTime) {
    var columns = new HashMap<String, Object>();
    columns.put("id", id.value());
    columns.put("public_id", publicId.value());
    columns.put("alias", alias.value());
    columns.put("display_name", displayName);
    if (description != null) {
      columns.put("description", description);
    }
    columns.put("viewer_is_studio_admin", viewerIsStudioAdmin);
    columns.put("created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    columns.put("update_time", OffsetDateTime.ofInstant(updateTime, ZoneOffset.UTC));
    return StubResultSets.fromMap(columns);
  }
}
