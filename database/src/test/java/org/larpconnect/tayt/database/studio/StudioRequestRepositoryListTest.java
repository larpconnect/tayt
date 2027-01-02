package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.transaction.support.TransactionTemplate;

final class StudioRequestRepositoryListTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000120");
  private static final UserId ADMIN_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000121");
  private static final StudioRequestId REQ_ID_1 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000122");
  private static final StudioRequestId REQ_ID_2 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000123");
  private static final StudioRequestId REQ_ID_3 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000124");
  private static final StudioRequestId REQ_ID_4 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000125");
  private static final PublicUserId USER_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440120");
  private static final PublicUserId ADMIN_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440121");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440122");
  private static final StudioAlias ALIAS_1 = StudioAlias.parse("lantern-guild");
  private static final StudioAlias ALIAS_2 = StudioAlias.parse("raven-collective");
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T10:00:00Z");
  private static final Instant DECIDED_AT = Instant.parse("2026-12-30T11:00:00Z");
  private static final Pattern DECLARED_ALIAS_PATTERN =
      Pattern.compile("(?:FROM|JOIN)\\s+[a-z_]+\\.[a-z_]+\\s+([a-z][a-z0-9_]*)\\b");
  private static final Pattern REFERENCED_ALIAS_PATTERN =
      Pattern.compile("\\b([a-z][a-z0-9_]*)\\.[a-z_]+\\b");
  private static final Set<String> SCHEMA_NAMES = Set.of("tayt_admin", "tayt_user");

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
  void listOwnRequests_paginatedAndFiltered_usesUserRlsPoolWithoutAdminOnlyTables() {
    enqueueOwnRequestsPagination();
    var repository = createRepository();

    var page1 =
        (StudioRequestOwnPageResult.Page)
            repository.listOwnRequests(USER_ID, Optional.empty(), 2, Optional.empty());
    var page2 =
        (StudioRequestOwnPageResult.Page)
            repository.listOwnRequests(USER_ID, Optional.empty(), 2, page1.nextPageToken());

    assertThat(page1.requests())
        .extracting(StudioRequestRecord::status)
        .containsExactly(StudioRequestStatus.PENDING, StudioRequestStatus.APPROVED);
    assertThat(page1.requests().get(1).approvedStudioPublicId()).contains(STUDIO_PUBLIC_ID);
    assertThat(page2.requests())
        .extracting(StudioRequestRecord::status)
        .containsExactly(StudioRequestStatus.REJECTED, StudioRequestStatus.CANCELLED);
    assertThat(page2.requests().getFirst().sharedReason()).contains("Please expand troupe name");
    assertThat(page2.nextPageToken()).isEmpty();
    assertOwnStatusFilters(repository);
    assertThat(adminTxManager.beginCount()).isZero();
    assertOwnQueryPrivacyInvariants();
    assertThat(userJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertOwnStatusFilters(StudioRequestRepository repository) {
    for (var status : StudioRequestStatus.values()) {
      userJdbcClient.enqueueScalar(USER_ID.value().toString()).enqueueQueryRows(ImmutableList.of());
      var page =
          (StudioRequestOwnPageResult.Page)
              repository.listOwnRequests(USER_ID, Optional.of(status), 10, Optional.of(""));
      assertThat(page.requests()).isEmpty();
    }
  }

  private void enqueueOwnRequestsPagination() {
    var pendingRow =
        requesterRow(
            REQ_ID_1, ALIAS_1, CREATED_AT, "Desc", "Note", true, null, null, null, null, null);
    var approvedRow =
        requesterRow(
            REQ_ID_2,
            ALIAS_2,
            CREATED_AT.minusSeconds(10),
            null,
            null,
            false,
            DECIDED_AT,
            STUDIO_PUBLIC_ID,
            null,
            null,
            null);
    var rejectedRow =
        requesterRow(
            REQ_ID_3,
            ALIAS_1,
            CREATED_AT.minusSeconds(20),
            null,
            null,
            false,
            null,
            null,
            DECIDED_AT,
            "Please expand troupe name",
            null);
    var cancelledRow =
        requesterRow(
            REQ_ID_4,
            ALIAS_1,
            CREATED_AT.minusSeconds(30),
            null,
            null,
            false,
            null,
            null,
            null,
            null,
            DECIDED_AT);
    userJdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRows(ImmutableList.of(pendingRow, approvedRow, rejectedRow))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRows(ImmutableList.of(rejectedRow, cancelledRow));
  }

  private void assertOwnQueryPrivacyInvariants() {
    for (var stmt : userJdbcClient.executedStatements()) {
      assertThat(stmt.transactionActive()).isTrue();
      assertThat(stmt.sql())
          .doesNotContain("reserved_studio_aliases")
          .doesNotContain("studio_request_approval_actors")
          .doesNotContain("studio_request_rejection_actors")
          .doesNotContain("studio_request_private_rejection_reasons");
    }
    assertThat(userJdbcClient.executedStatements().get(3).sql())
        .contains("AND (sr.created_at, sr.id) < (:cursorCreatedAt, :cursorRequestId)")
        .contains("ORDER BY sr.created_at DESC, sr.id DESC");
  }

  @Test
  void listOwnRequests_invalidPageSizeOrFilterMismatchedCursor_failsClosedWithoutDbQuery() {
    var repository = createRepository();
    assertThatThrownBy(
            () -> repository.listOwnRequests(USER_ID, Optional.empty(), 0, Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> repository.listOwnRequests(USER_ID, Optional.empty(), 101, Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);

    var adminToken = StudioRequestPageCursor.encode(false, Optional.empty(), CREATED_AT, REQ_ID_1);
    var pendingToken =
        StudioRequestPageCursor.encode(
            true, Optional.of(StudioRequestStatus.PENDING), CREATED_AT, REQ_ID_1);

    assertThat(repository.listOwnRequests(USER_ID, Optional.empty(), 20, Optional.of(adminToken)))
        .isEqualTo(new StudioRequestOwnPageResult.InvalidPageToken());
    assertThat(repository.listOwnRequests(USER_ID, Optional.empty(), 20, Optional.of(pendingToken)))
        .isEqualTo(new StudioRequestOwnPageResult.InvalidPageToken());
    assertThat(userTxManager.beginCount()).isZero();
    assertThat(adminTxManager.beginCount()).isZero();
  }

  @Test
  void listAdminRequests_nonAdminWithMalformedCursor_forbidsBeforeCursorDecoding() {
    adminJdbcClient.enqueueEmptyQuery().enqueueScalar(1);
    var repository = createRepository();

    var forbiddenBeforeCursor =
        repository.listAdminRequests(
            USER_ID, Optional.empty(), 20, Optional.of("not!even!valid!base64"));
    var invalidMineTrueCursor =
        repository.listAdminRequests(
            ADMIN_ID,
            Optional.empty(),
            20,
            Optional.of(
                StudioRequestPageCursor.encode(true, Optional.empty(), CREATED_AT, REQ_ID_1)));

    assertThat(forbiddenBeforeCursor)
        .isEqualTo(new StudioRequestAdminPageResult.NotInstanceAdmin());
    assertThat(invalidMineTrueCursor)
        .isEqualTo(new StudioRequestAdminPageResult.InvalidPageToken());
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void listAdminRequests_authorizedAdmin_paginatesFiltersEnrichesAndRedacts() {
    var pendingAdminRow =
        adminRow(REQ_ID_1, ALIAS_1, CREATED_AT, true, null, null, null, null, null);
    var rejectedAdminRow =
        adminRow(
            REQ_ID_2,
            ALIAS_2,
            CREATED_AT.minusSeconds(15),
            false,
            DECIDED_AT,
            "Shared reason",
            "Private ticket #42",
            ADMIN_PUBLIC_ID,
            "mod@example.org");
    adminJdbcClient
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of(pendingAdminRow, rejectedAdminRow))
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of(rejectedAdminRow))
        .enqueueScalar(1)
        .enqueueQueryRows(ImmutableList.of(pendingAdminRow));
    var repository = createRepository();

    var page1 =
        (StudioRequestAdminPageResult.Page)
            repository.listAdminRequests(ADMIN_ID, Optional.empty(), 1, Optional.empty());
    var page2 =
        (StudioRequestAdminPageResult.Page)
            repository.listAdminRequests(ADMIN_ID, Optional.empty(), 5, page1.nextPageToken());
    var filtered =
        (StudioRequestAdminPageResult.Page)
            repository.listAdminRequests(
                ADMIN_ID, Optional.of(StudioRequestStatus.PENDING), 5, Optional.of(""));

    assertThat(page1.requests()).hasSize(1);
    assertThat(page1.requests().getFirst().requesterEmail()).isEqualTo("ada@example.org");
    assertThat(page2.requests()).hasSize(1);
    assertThat(page2.requests().getFirst().decidedByEmail()).contains("mod@example.org");
    assertThat(page2.requests().getFirst().privateReason()).contains("Private ticket #42");
    assertThat(page2.requests().getFirst().toString()).doesNotContain("Private ticket #42");
    assertThat(filtered.requests()).hasSize(1);
    assertThat(adminJdbcClient.executedStatements().get(5).sql())
        .contains("WHERE oa.request_id IS NOT NULL");
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void adminAndRequesterQueries_allStatuses_joinCancellationsAndDeclareAllReferencedAliases() {
    var cancellationsJoin =
        "LEFT JOIN tayt_admin.studio_request_cancellations cn ON cn.request_id = sr.id";
    var repository = createRepository();

    for (var status : StudioRequestStatus.values()) {
      adminJdbcClient.enqueueScalar(1).enqueueQueryRows(ImmutableList.of());
      var page =
          (StudioRequestAdminPageResult.Page)
              repository.listAdminRequests(ADMIN_ID, Optional.of(status), 10, Optional.empty());
      assertThat(page.requests()).isEmpty();
      var executedSql = adminJdbcClient.executedStatements().getLast().sql();
      assertThat(executedSql).contains(cancellationsJoin);
      assertAllReferencedAliasesDeclared(executedSql);
    }

    assertThat(adminJdbcClient.executedStatements().getLast().sql())
        .contains("WHERE cn.request_id IS NOT NULL");
    assertThat(StudioRequestAdminQueries.FIND_ADMIN_REQUEST_BY_ID_SQL).contains(cancellationsJoin);
    assertAllReferencedAliasesDeclared(StudioRequestAdminQueries.FIND_ADMIN_REQUEST_BY_ID_SQL);
    assertThat(StudioRequestAdminQueries.FIND_REQUESTER_REQUEST_BY_ID_SQL)
        .contains(cancellationsJoin);
    assertAllReferencedAliasesDeclared(StudioRequestAdminQueries.FIND_REQUESTER_REQUEST_BY_ID_SQL);
    assertAllReferencedAliasesDeclared(StudioRequestUserQueries.REQUESTER_SELECT_PROJECTION);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertAllReferencedAliasesDeclared(String sql) {
    var declared = new HashSet<String>();
    var declaredMatcher = DECLARED_ALIAS_PATTERN.matcher(sql);
    while (declaredMatcher.find()) {
      declared.add(declaredMatcher.group(1));
    }
    var referenced = new HashSet<String>();
    var referencedMatcher = REFERENCED_ALIAS_PATTERN.matcher(sql);
    while (referencedMatcher.find()) {
      var prefix = referencedMatcher.group(1);
      if (!SCHEMA_NAMES.contains(prefix)) {
        referenced.add(prefix);
      }
    }
    assertThat(referenced).isNotEmpty().isSubsetOf(declared);
  }

  private StudioRequestRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return StudioRequestRepository.create(
        adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }

  private static ResultSet requesterRow(
      StudioRequestId id,
      StudioAlias alias,
      Instant createdAt,
      @Nullable String description,
      @Nullable String requestNote,
      boolean openAliasPresent,
      @Nullable Instant approvedAt,
      @Nullable PublicStudioId approvedStudioPublicId,
      @Nullable Instant rejectedAt,
      @Nullable String sharedReason,
      @Nullable Instant cancelledAt) {
    var columns = new HashMap<String, Object>();
    columns.put("id", id.value());
    columns.put("display_name", "Lantern Guild");
    columns.put("requested_alias", alias.value());
    columns.put("created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    columns.put("open_alias_present", openAliasPresent);
    putIfPresent(columns, "description", description);
    putIfPresent(columns, "request_note", requestNote);
    putInstantIfPresent(columns, "approved_at", approvedAt);
    if (approvedStudioPublicId != null) {
      columns.put("approved_studio_public_id", approvedStudioPublicId.value());
      columns.put("approved_studio_alias", alias.value());
    }
    putInstantIfPresent(columns, "rejected_at", rejectedAt);
    putIfPresent(columns, "shared_reason", sharedReason);
    putInstantIfPresent(columns, "cancelled_at", cancelledAt);
    return StubResultSets.fromMap(columns);
  }

  private static ResultSet adminRow(
      StudioRequestId id,
      StudioAlias alias,
      Instant createdAt,
      boolean openAliasPresent,
      @Nullable Instant rejectedAt,
      @Nullable String sharedReason,
      @Nullable String privateReason,
      @Nullable PublicUserId decidedByPublicId,
      @Nullable String decidedByEmail) {
    var columns = new HashMap<String, Object>();
    columns.put("id", id.value());
    columns.put("display_name", "Lantern Guild");
    columns.put("requested_alias", alias.value());
    columns.put("created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
    columns.put("open_alias_present", openAliasPresent);
    columns.put("requester_public_id", USER_PUBLIC_ID.value());
    columns.put("requester_display_name", "Ada Lovelace");
    columns.put("requester_email", "ada@example.org");
    putInstantIfPresent(columns, "rejected_at", rejectedAt);
    putIfPresent(columns, "shared_reason", sharedReason);
    putIfPresent(columns, "private_reason", privateReason);
    if (decidedByPublicId != null) {
      columns.put("decided_by_public_id", decidedByPublicId.value());
    }
    putIfPresent(columns, "decided_by_email", decidedByEmail);
    return StubResultSets.fromMap(columns);
  }

  private static void putIfPresent(Map<String, Object> map, String key, @Nullable Object value) {
    if (value != null) {
      map.put(key, value);
    }
  }

  private static void putInstantIfPresent(
      Map<String, Object> map, String key, @Nullable Instant value) {
    if (value != null) {
      map.put(key, OffsetDateTime.ofInstant(value, ZoneOffset.UTC));
    }
  }
}
