package org.larpconnect.tayt.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * Spring {@link Qualifier} identifying the {@code tayt_admin} administration {@link
 * javax.sql.DataSource}, {@link org.springframework.jdbc.core.simple.JdbcClient}, transaction
 * management, and {@link org.larpconnect.tayt.database.tx.AdminTransactionRunner} beans.
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Qualifier
public @interface AdminDatabase {}
