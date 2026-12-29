package org.larpconnect.tayt.database.studio;

/**
 * Package-private unchecked rollback signal raised when {@code INSERT INTO tayt_user.studios}
 * violates the unique {@code studios.alias} constraint so {@code AdminTransactionRunner} cleanly
 * rolls back the transaction before translating the outcome to {@link
 * CreateStudioOutcome.AliasAlreadyExists}.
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
