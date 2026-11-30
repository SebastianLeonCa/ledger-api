package com.sebastianleon.ledger.security.hmac;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Lee el body completo AL INICIO y lo entrega de nuevo a quien lo pida (el controller).
 *
 * <p>No usamos {@code ContentCachingRequestWrapper}: ese solo guarda el body a medida que alguien
 * lo consume, y aquí necesitamos verificar la firma antes de que llegue al controller.
 */
class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

  private final byte[] body;

  private CachedBodyHttpServletRequest(HttpServletRequest request, byte[] body) {
    super(request);
    this.body = body;
  }

  /** Lanza {@link BodyTooLargeException} si el body supera {@code maxBytes}. */
  static CachedBodyHttpServletRequest of(HttpServletRequest request, long maxBytes)
      throws IOException {
    byte[] body =
        request.getInputStream().readNBytes((int) Math.min(maxBytes + 1, Integer.MAX_VALUE));
    if (body.length > maxBytes) {
      throw new BodyTooLargeException();
    }
    return new CachedBodyHttpServletRequest(request, body);
  }

  byte[] body() {
    return body;
  }

  @Override
  public ServletInputStream getInputStream() {
    ByteArrayInputStream in = new ByteArrayInputStream(body);
    return new ServletInputStream() {
      @Override
      public boolean isFinished() {
        return in.available() == 0;
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void setReadListener(ReadListener listener) {
        throw new UnsupportedOperationException("Async reads not supported");
      }

      @Override
      public int read() {
        return in.read();
      }

      @Override
      public int read(byte[] b, int off, int len) {
        return in.read(b, off, len);
      }
    };
  }

  @Override
  public BufferedReader getReader() {
    Charset charset =
        getCharacterEncoding() == null
            ? StandardCharsets.UTF_8
            : Charset.forName(getCharacterEncoding());
    return new BufferedReader(new InputStreamReader(getInputStream(), charset));
  }

  static class BodyTooLargeException extends IOException {
    BodyTooLargeException() {
      super("Request body too large");
    }
  }
}
