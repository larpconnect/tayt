package org.larpconnect.tayt.api.web;

/**
 * Unchecked exception thrown when a request path contains malformed percent-encoding, invalid UTF-8
 * sequences, or forbidden encoded path characters.
 */
public final class InvalidRequestPathException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private InvalidRequestPathException(String message) {
    super(message);
  }

  /** Creates an {@link InvalidRequestPathException} with the given non-sensitive detail message. */
  public static InvalidRequestPathException create(String message) {
    return new InvalidRequestPathException(message);
  }
}
