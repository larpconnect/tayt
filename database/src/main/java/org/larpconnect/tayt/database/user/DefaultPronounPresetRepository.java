package org.larpconnect.tayt.database.user;

import com.google.common.collect.ImmutableList;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link PronounPresetRepository} delegating to {@link PronounPresetQueries} over the
 * primary {@code tayt_user} {@link JdbcClient}.
 */
final class DefaultPronounPresetRepository implements PronounPresetRepository {
  private final PronounPresetQueries queries;

  private DefaultPronounPresetRepository(PronounPresetQueries queries) {
    this.queries = queries;
  }

  static DefaultPronounPresetRepository create(JdbcClient userJdbcClient) {
    return createWithQueries(PronounPresetQueries.create(userJdbcClient));
  }

  private static DefaultPronounPresetRepository createWithQueries(PronounPresetQueries queries) {
    return new DefaultPronounPresetRepository(queries);
  }

  @Override
  public ImmutableList<PronounPresetRecord> listAll() {
    return queries.listAll();
  }
}
