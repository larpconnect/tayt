package org.larpconnect.tayt.database.user;

import com.google.common.collect.ImmutableList;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Read-only repository loading global curated pronoun presets from {@code
 * tayt_admin.pronoun_presets} over the {@code @Primary} {@code tayt_user} pool.
 */
public interface PronounPresetRepository {
  /**
   * Creates the default {@link PronounPresetRepository} backed by the primary {@code tayt_user}
   * {@link JdbcClient}.
   *
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @return configured {@link PronounPresetRepository}
   */
  static PronounPresetRepository create(JdbcClient userJdbcClient) {
    return DefaultPronounPresetRepository.create(userJdbcClient);
  }

  /**
   * Lists all curated pronoun presets ordered deterministically by {@code sort_order ASC, id ASC}.
   *
   * @return immutable ordered list of {@link PronounPresetRecord} entries
   */
  ImmutableList<PronounPresetRecord> listAll();
}
