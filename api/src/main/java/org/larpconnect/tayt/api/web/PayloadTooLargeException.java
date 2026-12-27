package org.larpconnect.tayt.api.web;

/**
 * Unchecked exception thrown when a mutating {@code /api/v1/*} request body stream exceeds the
 * configured maximum payload byte limit.
 */
public final class PayloadTooLargeException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final long maxBytes;

  private PayloadTooLargeException(long maxBytes) {
    super("Request payload exceeds the maximum permitted size of " + maxBytes + " bytes.");
    this.maxBytes = maxBytes;
  }

  /** Creates a {@link PayloadTooLargeException} for the exceeded {@code maxBytes} threshold. */
  public static PayloadTooLargeException exceeding(long maxBytes) {
    return new PayloadTooLargeException(maxBytes);
  }

  /** Returns the maximum permitted request payload size in bytes. */
  public long maxBytes() {
    return maxBytes;
  }
}
