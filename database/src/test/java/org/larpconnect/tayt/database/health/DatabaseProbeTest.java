package org.larpconnect.tayt.database.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.larpconnect.tayt.database.health.SelectOneJdbcStubs.stubSelectOne;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

@ExtendWith(MockitoExtension.class)
final class DatabaseProbeTest {
  private static final String USER_POOL_LABEL = "tayt_user";
  private static final String ADMIN_POOL_LABEL = "tayt_admin";

  private final JdbcClient userJdbcClient;
  private final JdbcClient.StatementSpec userStatementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> userQuerySpec;
  private final JdbcClient adminJdbcClient;
  private final JdbcClient.StatementSpec adminStatementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> adminQuerySpec;

  DatabaseProbeTest(
      @Mock JdbcClient userJdbcClient,
      @Mock JdbcClient.StatementSpec userStatementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> userQuerySpec,
      @Mock JdbcClient adminJdbcClient,
      @Mock JdbcClient.StatementSpec adminStatementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> adminQuerySpec) {
    this.userJdbcClient = userJdbcClient;
    this.userStatementSpec = userStatementSpec;
    this.userQuerySpec = userQuerySpec;
    this.adminJdbcClient = adminJdbcClient;
    this.adminStatementSpec = adminStatementSpec;
    this.adminQuerySpec = adminQuerySpec;
  }

  @Test
  void create_validPoolLabel_retainsPoolLabel() {
    var probe = DefaultDatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.poolLabel()).isEqualTo(USER_POOL_LABEL);
  }

  @Test
  void create_blankPoolLabel_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> DatabaseProbe.create(userJdbcClient, "   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("poolLabel");
  }

  @Test
  void isExpectedProbeValue_expectedOne_returnsTrue() {
    var probe = DefaultDatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isExpectedProbeValue(Optional.of(1))).isTrue();
  }

  @Test
  void isExpectedProbeValue_unexpectedValue_returnsFalse() {
    var probe = DefaultDatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isExpectedProbeValue(Optional.of(0))).isFalse();
  }

  @Test
  void isExpectedProbeValue_empty_returnsFalse() {
    var probe = DefaultDatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isExpectedProbeValue(Optional.empty())).isFalse();
  }

  @Test
  void isAvailable_selectOneReturnsOne_returnsTrue() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    var probe = DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isAvailable()).isTrue();
  }

  @Test
  void isAvailable_selectOneReturnsUnexpectedValue_returnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(0));
    var probe = DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isAvailable()).isFalse();
  }

  @Test
  void isAvailable_selectOneReturnsEmptyResult_returnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.empty());
    var probe = DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL);

    assertThat(probe.isAvailable()).isFalse();
  }

  @Test
  void isAvailable_dataAccessExceptionThrown_logsPoolLabelAndReturnsFalse(@Mock Logger logger) {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    var failure = new DataAccessResourceFailureException("Database unreachable");
    when(userQuerySpec.optional()).thenThrow(failure);
    var probe = DefaultDatabaseProbe.create(userJdbcClient, USER_POOL_LABEL, logger);

    assertThat(probe.isAvailable()).isFalse();
    verify(logger).warn("Database health probe query failed for pool {}", USER_POOL_LABEL, failure);
  }

  @Test
  void isAvailable_adminPoolDataAccessExceptionThrown_logsAdminPoolLabelAndReturnsFalse(
      @Mock Logger logger) {
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    var failure = new DataAccessResourceFailureException("Admin database unreachable");
    when(adminQuerySpec.optional()).thenThrow(failure);
    var probe = DefaultDatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL, logger);

    assertThat(probe.isAvailable()).isFalse();
    verify(logger)
        .warn("Database health probe query failed for pool {}", ADMIN_POOL_LABEL, failure);
  }

  @Test
  void continueIfAvailable_primaryAvailableAndSecondaryAvailable_returnsTrue() {
    var probe = CompositeDatabaseProbe.create(() -> true, () -> true);
    var secondaryInvoked = new AtomicBoolean(false);

    var available =
        probe.continueIfAvailable(
            true,
            () -> {
              secondaryInvoked.set(true);
              return true;
            });

    assertThat(available).isTrue();
    assertThat(secondaryInvoked).isTrue();
  }

  @Test
  void continueIfAvailable_primaryAvailableAndSecondaryUnavailable_returnsFalse() {
    var probe = CompositeDatabaseProbe.create(() -> true, () -> false);
    var secondaryInvoked = new AtomicBoolean(false);

    var available =
        probe.continueIfAvailable(
            true,
            () -> {
              secondaryInvoked.set(true);
              return false;
            });

    assertThat(available).isFalse();
    assertThat(secondaryInvoked).isTrue();
  }

  @Test
  void continueIfAvailable_primaryUnavailable_shortCircuitsSecondaryAndReturnsFalse() {
    var probe = CompositeDatabaseProbe.create(() -> false, () -> true);
    var secondaryInvoked = new AtomicBoolean(false);

    var available =
        probe.continueIfAvailable(
            false,
            () -> {
              secondaryInvoked.set(true);
              return true;
            });

    assertThat(available).isFalse();
    assertThat(secondaryInvoked).isFalse();
  }

  @Test
  void createComposite_bothPoolsUp_returnsTrue() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional()).thenReturn(Optional.of(1));
    var probe =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));

    assertThat(probe.isAvailable()).isTrue();
  }

  @Test
  void createComposite_userPoolDown_shortCircuitsAdminProbeAndReturnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("User pool unreachable"));
    var probe =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));

    assertThat(probe.isAvailable()).isFalse();
    verifyNoInteractions(adminJdbcClient);
  }

  @Test
  void createComposite_userPoolUpAdminPoolDown_returnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("Admin pool unreachable"));
    var probe =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));

    assertThat(probe.isAvailable()).isFalse();
  }

  @Test
  void createComposite_userPoolUnexpectedScalar_shortCircuitsAdminProbeAndReturnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(0));
    var probe =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));

    assertThat(probe.isAvailable()).isFalse();
    verifyNoInteractions(adminJdbcClient);
  }

  @Test
  void createComposite_userPoolUpAdminPoolEmptyResult_returnsFalse() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional()).thenReturn(Optional.empty());
    var probe =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));

    assertThat(probe.isAvailable()).isFalse();
  }
}
