package org.larpconnect.tayt.database.user;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.larpconnect.tayt.common.id.EntityId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operation reading curated {@code tayt_admin.pronoun_presets} rows via the
 * {@code @Primary} {@code tayt_user} read-only {@code SELECT} grant.
 */
final class PronounPresetQueries {
  static final String LIST_ALL_SQL =
      """
      SELECT id, label, sort_order
      FROM tayt_admin.pronoun_presets
      ORDER BY sort_order ASC, id ASC LIMIT 1000
      """;

  private final JdbcClient userJdbcClient;

  private PronounPresetQueries(JdbcClient userJdbcClient) {
    this.userJdbcClient = userJdbcClient;
  }

  static PronounPresetQueries create(JdbcClient userJdbcClient) {
    return new PronounPresetQueries(userJdbcClient);
  }

  ImmutableList<PronounPresetRecord> listAll() {
    return ImmutableList.copyOf(
        userJdbcClient.sql(LIST_ALL_SQL).query(PronounPresetQueries::mapPresetRow).list());
  }

  private static PronounPresetRecord mapPresetRow(ResultSet rs, int rowNum) throws SQLException {
    var id = requireNonNull(rs.getObject("id", UUID.class), "pronoun_presets.id must not be null");
    var label = requireNonNull(rs.getString("label"), "pronoun_presets.label must not be null");
    var sortOrder = rs.getInt("sort_order");
    return new PronounPresetRecord(new EntityId(id), label, sortOrder);
  }
}
