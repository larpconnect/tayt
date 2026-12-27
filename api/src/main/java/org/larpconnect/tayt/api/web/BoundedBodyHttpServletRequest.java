package org.larpconnect.tayt.api.web;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import org.jspecify.annotations.Nullable;

/**
 * {@link HttpServletRequestWrapper} capping total bytes read through {@link #getInputStream()} or
 * {@link #getReader()} to {@code maxBytes}.
 */
final class BoundedBodyHttpServletRequest extends HttpServletRequestWrapper {
  private final long maxBytes;
  private @Nullable BoundedServletInputStream boundedStream;
  private @Nullable BufferedReader boundedReader;
  private boolean streamAcquired;
  private boolean readerAcquired;

  private BoundedBodyHttpServletRequest(HttpServletRequest request, long maxBytes) {
    super(request);
    this.maxBytes = maxBytes;
  }

  static BoundedBodyHttpServletRequest wrap(HttpServletRequest request, long maxBytes) {
    return new BoundedBodyHttpServletRequest(request, maxBytes);
  }

  @Override
  public ServletInputStream getInputStream() throws IOException {
    if (readerAcquired) {
      throw new IllegalStateException("getReader() has already been called on this request");
    }
    streamAcquired = true;
    return ensureBoundedStream();
  }

  @Override
  public BufferedReader getReader() throws IOException {
    if (streamAcquired) {
      throw new IllegalStateException("getInputStream() has already been called on this request");
    }
    readerAcquired = true;
    var existing = boundedReader;
    if (existing != null) {
      return existing;
    }
    var charset = resolveRequestCharset(getCharacterEncoding());
    var stream = ensureBoundedStream();
    var reader = createBufferedReader(createInputStreamReader(stream, charset));
    boundedReader = reader;
    return reader;
  }

  private BoundedServletInputStream ensureBoundedStream() throws IOException {
    var existing = boundedStream;
    if (existing != null) {
      return existing;
    }
    var created = BoundedServletInputStream.create(super.getInputStream(), maxBytes);
    boundedStream = created;
    return created;
  }

  private static Charset resolveRequestCharset(@Nullable String encoding)
      throws UnsupportedEncodingException {
    if (encoding == null || encoding.isBlank()) {
      return StandardCharsets.UTF_8;
    }
    try {
      return Charset.forName(encoding);
    } catch (IllegalCharsetNameException | UnsupportedCharsetException ex) {
      throw unsupportedEncoding(encoding);
    }
  }

  private static UnsupportedEncodingException unsupportedEncoding(String encoding) {
    return new UnsupportedEncodingException(encoding);
  }

  private static InputStreamReader createInputStreamReader(
      ServletInputStream stream, Charset charset) {
    return new InputStreamReader(stream, charset);
  }

  private static BufferedReader createBufferedReader(InputStreamReader reader) {
    return new BufferedReader(reader);
  }
}
