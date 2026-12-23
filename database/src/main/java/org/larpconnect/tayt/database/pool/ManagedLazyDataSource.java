package org.larpconnect.tayt.database.pool;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;

/**
 * {@link LazyConnectionDataSourceProxy} owning the lifecycle of its underlying {@link
 * HikariDataSource} so Spring closes the pool cleanly on shutdown without exposing the raw pool as
 * a separate bean.
 */
final class ManagedLazyDataSource extends LazyConnectionDataSourceProxy implements DisposableBean {
  private final HikariDataSource hikariDataSource;

  private ManagedLazyDataSource(HikariDataSource hikariDataSource) {
    super(hikariDataSource);
    this.hikariDataSource = hikariDataSource;
  }

  static ManagedLazyDataSource create(HikariDataSource hikariDataSource) {
    return new ManagedLazyDataSource(hikariDataSource);
  }

  @Override
  public void destroy() {
    hikariDataSource.close();
  }
}
