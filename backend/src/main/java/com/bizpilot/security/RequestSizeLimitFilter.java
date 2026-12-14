package com.bizpilot.security;

import com.bizpilot.common.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Caps API request body size to protect limited JVM heap memory on 512 MB instances, checking both
 * Content-Length upfront and chunked stream reads.
 */
public class RequestSizeLimitFilter extends OncePerRequestFilter {

  private final long maxBodyBytes;
  private final ObjectMapper objectMapper;

  public RequestSizeLimitFilter(long maxBodyBytes, ObjectMapper objectMapper) {
    this.maxBodyBytes = Math.max(1024L, maxBodyBytes);
    this.objectMapper = objectMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return path == null || !path.startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    long contentLength = request.getContentLengthLong();
    if (contentLength > maxBodyBytes) {
      writeTooLargeResponse(response);
      return;
    }

    BoundedBodyRequestWrapper wrapped = new BoundedBodyRequestWrapper(request, maxBodyBytes);
    try {
      filterChain.doFilter(wrapped, response);
    } catch (PayloadTooLargeException ex) {
      if (!response.isCommitted()) {
        response.resetBuffer();
        writeTooLargeResponse(response);
      }
    } catch (ServletException ex) {
      if (hasPayloadTooLargeCause(ex) && !response.isCommitted()) {
        response.resetBuffer();
        writeTooLargeResponse(response);
        return;
      }
      throw ex;
    }
  }

  private static boolean hasPayloadTooLargeCause(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof PayloadTooLargeException) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  private void writeTooLargeResponse(HttpServletResponse response) throws IOException {
    response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(
        response.getWriter(),
        new ApiError(
            "PAYLOAD_TOO_LARGE",
            "Request body exceeds the maximum allowed size of " + maxBodyBytes + " bytes."));
  }

  static final class PayloadTooLargeException extends RuntimeException {
    PayloadTooLargeException() {
      super("Request body exceeds maximum allowed size.");
    }
  }

  private static final class BoundedBodyRequestWrapper extends HttpServletRequestWrapper {
    private final long maxBytes;
    private BoundedServletInputStream boundedStream;

    BoundedBodyRequestWrapper(HttpServletRequest request, long maxBytes) {
      super(request);
      this.maxBytes = maxBytes;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (boundedStream == null) {
        boundedStream = new BoundedServletInputStream(super.getInputStream(), maxBytes);
      }
      return boundedStream;
    }

    @Override
    public BufferedReader getReader() throws IOException {
      String enc = getCharacterEncoding();
      Charset charset = enc != null ? Charset.forName(enc) : StandardCharsets.UTF_8;
      return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }
  }

  private static final class BoundedServletInputStream extends ServletInputStream {
    private final ServletInputStream delegate;
    private final long maxBytes;
    private long bytesRead = 0L;

    BoundedServletInputStream(ServletInputStream delegate, long maxBytes) {
      this.delegate = delegate;
      this.maxBytes = maxBytes;
    }

    @Override
    public int read() throws IOException {
      int b = delegate.read();
      if (b != -1) {
        incrementAndCheck(1);
      }
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int count = delegate.read(b, off, len);
      if (count > 0) {
        incrementAndCheck(count);
      }
      return count;
    }

    private void incrementAndCheck(int count) {
      bytesRead += count;
      if (bytesRead > maxBytes) {
        throw new PayloadTooLargeException();
      }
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
  }
}
