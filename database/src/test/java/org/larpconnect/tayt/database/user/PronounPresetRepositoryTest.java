package org.larpconnect.tayt.database.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.springframework.dao.DataAccessResourceFailureException;

final class PronounPresetRepositoryTest {
  private static final EntityId FIRST_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final EntityId SECOND_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000002");

  @Test
  void listAll_seededAndEmptyTables_queriesSchemaQualifiedPresetsOrderedBySortOrder() {
    var txManager = new RecordingTransactionManager();
    var jdbcClient = new RecordingJdbcClient(txManager);
    jdbcClient
        .enqueueQueryRows(
            List.of(presetRow(FIRST_ID, "he/him", 1), presetRow(SECOND_ID, "she/her", 2)))
        .enqueueEmptyQuery();
    var repository = PronounPresetRepository.create(jdbcClient);

    var presets = repository.listAll();
    var empty = repository.listAll();

    assertThat(presets)
        .containsExactly(
            new PronounPresetRecord(FIRST_ID, "he/him", 1),
            new PronounPresetRecord(SECOND_ID, "she/her", 2));
    assertThat(empty).isEmpty();
    assertThat(txManager.beginCount()).isZero();

    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(2);
    assertThat(statements.get(0).sql())
        .contains("SELECT id, label, sort_order")
        .contains("FROM tayt_admin.pronoun_presets")
        .contains("ORDER BY sort_order ASC, id ASC LIMIT 1000");
    assertThat(statements.get(0).transactionActive()).isFalse();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void listAll_queryFailure_propagatesException() {
    var txManager = new RecordingTransactionManager();
    var jdbcClient = new RecordingJdbcClient(txManager);
    jdbcClient.enqueueFailure(new DataAccessResourceFailureException("presets query failed"));
    var repository = PronounPresetRepository.create(jdbcClient);

    assertThatThrownBy(repository::listAll)
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("presets query failed");
  }

  private static ResultSet presetRow(EntityId id, String label, int sortOrder) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id", id.value(),
            "label", label,
            "sort_order", sortOrder));
  }
}
