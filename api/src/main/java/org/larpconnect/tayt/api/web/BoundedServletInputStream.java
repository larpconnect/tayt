package org.larpconnect.tayt.api.web;

import static java.util.Objects.checkFromIndexSize;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import java.io.IOException;

/**
 * {@link ServletInputStream} decorator enforcing a strict maximum byte budget and throwing {@link
 * PayloadTooLargeException} as soon as more than {@code maxBytes} bytes are read or skipped.
 */
final class BoundedServletInputStream extends ServletInputStream {
  private final ServletInputStream delegate;
  private final long maxBytes;
  private long bytesRead;

  private BoundedServletInputStream(ServletInputStream delegate, long maxBytes) {
    this.delegate = delegate;
    this.maxBytes = maxBytes;
  }

  static BoundedServletInputStream create(ServletInputStream delegate, long maxBytes) {
    return new BoundedServletInputStream(delegate, maxBytes);
  }

  @Override
  public int read() throws IOException {
    var next = delegate.read();
    if (next != -1) {
      recordBytes(1L);
    }
    return next;
  }

  @Override
  public int read(byte[] buffer, int offset, int length) throws IOException {
    checkFromIndexSize(offset, length, buffer.length);
    if (length == 0) {
      return 0;
    }
    var maxChunk = clampReadAllowance(length);
    var count = delegate.read(buffer, offset, maxChunk);
    if (count > 0) {
      recordBytes(count);
    }
    return count;
  }

  @Override
  public long skip(long count) throws IOException {
    if (count <= 0L) {
      return 0L;
    }
    var maxSkip = Math.min(count, remainingPlusOne());
    var skipped = delegate.skip(maxSkip);
    if (skipped > 0L) {
      recordBytes(skipped);
    }
    return skipped;
  }

  @Override
  public int available() throws IOException {
    return delegate.available();
  }

  @Override
  public void close() throws IOException {
    delegate.close();
  }

  @Override
  public boolean isFinished() {
    return delegate.isFinished();
  }

  @Override
  public boolean isReady() {
    return delegate.isReady();
  }

  @Override
  public void setReadListener(ReadListener readListener) {
    delegate.setReadListener(readListener);
  }

  private int clampReadAllowance(int requestedLength) {
    return (int) Math.min(requestedLength, remainingPlusOne());
  }

  private long remainingPlusOne() {
    return Math.max(1L, (maxBytes - bytesRead) + 1L);
  }

  private void recordBytes(long count) {
    bytesRead += count;
    if (bytesRead > maxBytes) {
      throw PayloadTooLargeException.exceeding(maxBytes);
    }
  }
}
