package com.bizpilot.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Resolves the caller's IP address safely without blindly trusting client-supplied
 * X-Forwarded-For, True-Client-IP, or CF-Connecting-IP headers.
 *
 * <p>In PROXY_INDEPENDENT mode (default when reverse-proxy trust boundaries are not established),
 * {@link #resolveVerifiedClientIp(HttpServletRequest)} explicitly returns {@link Optional#empty()}
 * so shared proxy peer addresses are never reused as per-user rate-limit keys. In VERIFIED_IP mode,
 * X-Forwarded-For is consulted only when the raw socket peer matches a configured trusted proxy
 * CIDR, combining duplicate headers in order and walking right-to-left without DNS lookups.
 */
@Component
public class ClientIpResolver {

  public static final String RAW_REMOTE_ADDR_ATTR =
      ClientIpResolver.class.getName() + ".RAW_REMOTE_ADDR";
  public static final String RAW_XFF_VALUES_ATTR =
      ClientIpResolver.class.getName() + ".RAW_XFF_VALUES";

  private static final int MAX_XFF_HEADER_TOTAL_CHARS = 2048;
  private static final int MAX_XFF_HOPS = 20;

  private final RateLimitProperties properties;
  private final List<CidrRange> trustedProxyRanges;

  public ClientIpResolver(RateLimitProperties properties) {
    this.properties = properties;
    this.trustedProxyRanges = parseTrustedProxies(properties.getTrustedProxies());
  }

  public boolean isVerifiedIpMode() {
    return properties.getClientIpMode() == RateLimitProperties.ClientIpMode.VERIFIED_IP;
  }

  /**
   * Returns a verified client IP only when running in VERIFIED_IP mode; otherwise returns empty to
   * indicate that trusted client IPs are unavailable behind an unverified reverse proxy.
   */
  public Optional<String> resolveVerifiedClientIp(HttpServletRequest request) {
    if (!isVerifiedIpMode()) {
      return Optional.empty();
    }
    return Optional.of(resolveClientIp(request));
  }

  public String resolveClientIp(HttpServletRequest request) {
    String rawRemoteAddr = (String) request.getAttribute(RAW_REMOTE_ADDR_ATTR);
    if (rawRemoteAddr == null) {
      rawRemoteAddr = request.getRemoteAddr();
    }
    InetAddress peerAddress = parseIpLiteral(rawRemoteAddr);
    String canonicalPeer =
        peerAddress != null ? peerAddress.getHostAddress() : sanitizeFallback(rawRemoteAddr);

    if (peerAddress == null || !isTrustedProxy(peerAddress)) {
      return canonicalPeer;
    }

    List<String> xffHeaders = extractXffHeaders(request);
    if (xffHeaders.isEmpty()) {
      return canonicalPeer;
    }

    List<String> tokens = new ArrayList<>();
    int totalChars = 0;
    for (String headerLine : xffHeaders) {
      if (headerLine == null || headerLine.isBlank()) {
        continue;
      }
      totalChars += headerLine.length();
      if (totalChars > MAX_XFF_HEADER_TOTAL_CHARS) {
        return canonicalPeer;
      }
      String[] parts = headerLine.split(",", -1);
      for (String part : parts) {
        tokens.add(part);
        if (tokens.size() > MAX_XFF_HOPS) {
          return canonicalPeer;
        }
      }
    }

    if (tokens.isEmpty()) {
      return canonicalPeer;
    }

    for (int i = tokens.size() - 1; i >= 0; i--) {
      InetAddress hop = parseIpLiteral(tokens.get(i));
      if (hop == null) {
        // Malformed/non-IP entry encountered on the trusted side of the chain -> fail closed.
        return canonicalPeer;
      }
      if (!isTrustedProxy(hop)) {
        return hop.getHostAddress();
      }
    }

    InetAddress firstValid = parseIpLiteral(tokens.getFirst());
    return firstValid != null ? firstValid.getHostAddress() : canonicalPeer;
  }

  @SuppressWarnings("unchecked")
  private static List<String> extractXffHeaders(HttpServletRequest request) {
    Object attr = request.getAttribute(RAW_XFF_VALUES_ATTR);
    if (attr instanceof List<?> list) {
      return (List<String>) list;
    }
    Enumeration<String> headerEnum = request.getHeaders("X-Forwarded-For");
    return headerEnum != null ? Collections.list(headerEnum) : List.of();
  }

  private boolean isTrustedProxy(InetAddress address) {
    for (CidrRange range : trustedProxyRanges) {
      if (range.matches(address)) {
        return true;
      }
    }
    return false;
  }

  private static List<CidrRange> parseTrustedProxies(String csv) {
    if (csv == null || csv.isBlank()) {
      return List.of();
    }
    List<CidrRange> ranges = new ArrayList<>();
    for (String entry : csv.split(",")) {
      String trimmed = entry.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      CidrRange parsed = CidrRange.parse(trimmed);
      if (parsed != null) {
        ranges.add(parsed);
      }
    }
    return List.copyOf(ranges);
  }

  /** Parses strictly numeric IPv4 or IPv6 literals without triggering DNS lookups. */
  static InetAddress parseIpLiteral(String raw) {
    if (raw == null) {
      return null;
    }
    String s = raw.trim();
    if (s.isEmpty() || s.length() > 64) {
      return null;
    }
    if (s.startsWith("[") && s.endsWith("]") && s.length() > 2) {
      s = s.substring(1, s.length() - 1);
    }
    int zoneIdx = s.indexOf('%');
    if (zoneIdx >= 0) {
      s = s.substring(0, zoneIdx);
    }
    if (s.isEmpty()) {
      return null;
    }

    boolean hasColon = s.indexOf(':') >= 0;
    if (!hasColon) {
      if (!isStrictIpv4Literal(s)) {
        return null;
      }
    } else {
      for (int i = 0; i < s.length(); i++) {
        char ch = s.charAt(i);
        boolean hex =
            (ch >= '0' && ch <= '9')
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F');
        if (!hex && ch != ':' && ch != '.') {
          return null;
        }
      }
    }

    try {
      return InetAddress.getByName(s);
    } catch (UnknownHostException ex) {
      return null;
    }
  }

  private static boolean isStrictIpv4Literal(String s) {
    String[] octets = s.split("\\.", -1);
    if (octets.length != 4) {
      return false;
    }
    for (String octet : octets) {
      if (octet.isEmpty() || octet.length() > 3) {
        return false;
      }
      int val = 0;
      for (int i = 0; i < octet.length(); i++) {
        char ch = octet.charAt(i);
        if (ch < '0' || ch > '9') {
          return false;
        }
        val = val * 10 + (ch - '0');
      }
      if (val > 255) {
        return false;
      }
    }
    return true;
  }

  private static String sanitizeFallback(String raw) {
    if (raw == null || raw.isBlank()) {
      return "unknown";
    }
    String trimmed = raw.trim();
    return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
  }

  private record CidrRange(byte[] networkBytes, int prefixLength) {
    static CidrRange parse(String cidrText) {
      String ipPart = cidrText;
      int slash = cidrText.indexOf('/');
      Integer explicitPrefix = null;
      if (slash >= 0) {
        ipPart = cidrText.substring(0, slash).trim();
        try {
          explicitPrefix = Integer.parseInt(cidrText.substring(slash + 1).trim());
        } catch (NumberFormatException ex) {
          return null;
        }
      }
      InetAddress addr = parseIpLiteral(ipPart);
      if (addr == null) {
        return null;
      }
      byte[] bytes = addr.getAddress();
      int maxBits = bytes.length * 8;
      int prefix = explicitPrefix == null ? maxBits : explicitPrefix;
      if (prefix < 0 || prefix > maxBits) {
        return null;
      }
      return new CidrRange(bytes, prefix);
    }

    boolean matches(InetAddress candidate) {
      byte[] target = candidate.getAddress();
      if (target.length != networkBytes.length) {
        return false;
      }
      int fullBytes = prefixLength / 8;
      for (int i = 0; i < fullBytes; i++) {
        if (networkBytes[i] != target[i]) {
          return false;
        }
      }
      int remainingBits = prefixLength % 8;
      if (remainingBits == 0) {
        return true;
      }
      int mask = (0xFF << (8 - remainingBits)) & 0xFF;
      return (networkBytes[fullBytes] & mask) == (target[fullBytes] & mask);
    }
  }
}
