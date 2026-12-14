package com.bizpilot.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Captures raw TCP peer address and all raw X-Forwarded-For headers before ForwardedHeaderFilter
 * runs, and scrubs spoofable host/port/prefix/scheme forwarding headers.
 */
public class ClientIpCaptureFilter extends OncePerRequestFilter {

  private static final Set<String> BLOCKED_FORWARDED_HEADERS =
      Set.of(
          "forwarded",
          "x-forwarded-host",
          "x-forwarded-port",
          "x-forwarded-prefix",
          "x-forwarded-server",
          "true-client-ip",
          "cf-connecting-ip");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (request.getAttribute(ClientIpResolver.RAW_REMOTE_ADDR_ATTR) == null) {
      request.setAttribute(ClientIpResolver.RAW_REMOTE_ADDR_ATTR, request.getRemoteAddr());
    }
    if (request.getAttribute(ClientIpResolver.RAW_XFF_VALUES_ATTR) == null) {
      Enumeration<String> xffEnum = request.getHeaders("X-Forwarded-For");
      List<String> xffValues = xffEnum != null ? Collections.list(xffEnum) : List.of();
      request.setAttribute(ClientIpResolver.RAW_XFF_VALUES_ATTR, List.copyOf(xffValues));
    }

    filterChain.doFilter(new ForwardedHeaderSanitizingRequestWrapper(request), response);
  }

  /**
   * Prevents X-Forwarded-Host, X-Forwarded-Port, X-Forwarded-Prefix, and RFC 7239 Forwarded
   * manipulation while permitting only valid "http"/"https" values on X-Forwarded-Proto.
   */
  static final class ForwardedHeaderSanitizingRequestWrapper extends HttpServletRequestWrapper {

    ForwardedHeaderSanitizingRequestWrapper(HttpServletRequest request) {
      super(request);
    }

    @Override
    public String getHeader(String name) {
      if (name == null) {
        return null;
      }
      String lower = name.toLowerCase(Locale.ROOT);
      if (BLOCKED_FORWARDED_HEADERS.contains(lower)) {
        return null;
      }
      if ("x-forwarded-proto".equals(lower)) {
        return sanitizeProto(super.getHeader(name));
      }
      return super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
      if (name == null) {
        return Collections.emptyEnumeration();
      }
      String lower = name.toLowerCase(Locale.ROOT);
      if (BLOCKED_FORWARDED_HEADERS.contains(lower)) {
        return Collections.emptyEnumeration();
      }
      if ("x-forwarded-proto".equals(lower)) {
        String valid = sanitizeProto(super.getHeader(name));
        return valid == null
            ? Collections.emptyEnumeration()
            : Collections.enumeration(List.of(valid));
      }
      return super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
      List<String> filtered =
          Collections.list(super.getHeaderNames()).stream()
              .filter(
                  h -> {
                    String lower = h.toLowerCase(Locale.ROOT);
                    if (BLOCKED_FORWARDED_HEADERS.contains(lower)) {
                      return false;
                    }
                    if ("x-forwarded-proto".equals(lower)) {
                      return sanitizeProto(super.getHeader(h)) != null;
                    }
                    return true;
                  })
              .toList();
      return Collections.enumeration(filtered);
    }

    private static String sanitizeProto(String raw) {
      if (raw == null) {
        return null;
      }
      String normalized = raw.trim().toLowerCase(Locale.ROOT);
      if ("https".equals(normalized) || "http".equals(normalized)) {
        return normalized;
      }
      return null;
    }
  }
}
