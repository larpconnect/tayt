package org.larpconnect.tayt.database.studio;

/**
 * Package-private unchecked rollback signal raised when claiming a Studio alias violates {@code
 * tayt_admin.reserved_studio_aliases}, {@code tayt_user.studios}, or {@code
 * tayt_admin.studio_request_open_aliases} uniqueness so {@code AdminTransactionRunner} cleanly
 * rolls back the transaction before translating to a duplicate-alias outcome.
 */
final class AliasConflictException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private AliasConflictException(Throwable cause) {
    super("Studio alias already exists", cause);
  }

  static AliasConflictException create(Throwable cause) {
    return new AliasConflictException(cause);
  }
}
