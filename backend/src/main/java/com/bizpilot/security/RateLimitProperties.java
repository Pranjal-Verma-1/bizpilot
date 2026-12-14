package com.bizpilot.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "bizpilot.rate-limit")
public class RateLimitProperties {

  public enum ClientIpMode {
    /**
     * Safe default when no verified reverse-proxy trust boundary exists (e.g. Render Free).
     * Shared proxy peer IPs and unverified forwarding headers are ignored for throttling.
     */
    PROXY_INDEPENDENT,
    /**
     * Direct-to-origin or verified reverse-proxy environment with explicit trusted-proxies CIDRs.
     */
    VERIFIED_IP
  }

  /**
   * Trust strategy for client IP resolution. Defaults to PROXY_INDEPENDENT so unverified
   * shared proxy peers cannot collapse unrelated users into one rate-limit bucket.
   */
  private ClientIpMode clientIpMode = ClientIpMode.PROXY_INDEPENDENT;

  /**
   * Comma-separated IP addresses or CIDRs of trusted reverse proxies allowed to supply
   * X-Forwarded-For in VERIFIED_IP mode. Empty by default so direct clients cannot spoof their IP.
   */
  private String trustedProxies = "";

  /** Maximum number of entries kept in memory before expired/oldest eviction runs. */
  private int maxEntries = 10_000;

  private LoginLimits login = new LoginLimits();
  private RegisterLimits register = new RegisterLimits();
  private AssistantLimits assistant = new AssistantLimits();
  private AuthConcurrencyLimits authConcurrency = new AuthConcurrencyLimits();

  public AuthConcurrencyLimits getAuthConcurrency() {
    return authConcurrency;
  }

  public void setAuthConcurrency(AuthConcurrencyLimits authConcurrency) {
    this.authConcurrency = authConcurrency != null ? authConcurrency : new AuthConcurrencyLimits();
  }

  public ClientIpMode getClientIpMode() {
    return clientIpMode;
  }

  public void setClientIpMode(ClientIpMode clientIpMode) {
    this.clientIpMode = clientIpMode != null ? clientIpMode : ClientIpMode.PROXY_INDEPENDENT;
  }

  public String getTrustedProxies() {
    return trustedProxies;
  }

  public void setTrustedProxies(String trustedProxies) {
    this.trustedProxies = trustedProxies == null ? "" : trustedProxies;
  }

  public int getMaxEntries() {
    return maxEntries;
  }

  public void setMaxEntries(int maxEntries) {
    this.maxEntries = Math.max(100, maxEntries);
  }

  public LoginLimits getLogin() {
    return login;
  }

  public void setLogin(LoginLimits login) {
    this.login = login != null ? login : new LoginLimits();
  }

  public RegisterLimits getRegister() {
    return register;
  }

  public void setRegister(RegisterLimits register) {
    this.register = register != null ? register : new RegisterLimits();
  }

  public AssistantLimits getAssistant() {
    return assistant;
  }

  public void setAssistant(AssistantLimits assistant) {
    this.assistant = assistant != null ? assistant : new AssistantLimits();
  }

  public static class LoginLimits {
    private int maxFailedPerIp = 5;
    private int maxFailedPerIpAndAccount = 5;
    private int maxFailedPerAccount = 15;
    private int maxFailedPerAccountProxyIndependent = 5;
    private int globalMaxFailedPerMinute = 60;
    private Duration window = Duration.ofMinutes(1);

    public int getMaxFailedPerIp() {
      return maxFailedPerIp;
    }

    public void setMaxFailedPerIp(int maxFailedPerIp) {
      this.maxFailedPerIp = Math.max(1, maxFailedPerIp);
    }

    public int getMaxFailedPerIpAndAccount() {
      return maxFailedPerIpAndAccount;
    }

    public void setMaxFailedPerIpAndAccount(int maxFailedPerIpAndAccount) {
      this.maxFailedPerIpAndAccount = Math.max(1, maxFailedPerIpAndAccount);
    }

    public int getMaxFailedPerAccount() {
      return maxFailedPerAccount;
    }

    public void setMaxFailedPerAccount(int maxFailedPerAccount) {
      this.maxFailedPerAccount = Math.max(1, maxFailedPerAccount);
    }

    public int getMaxFailedPerAccountProxyIndependent() {
      return maxFailedPerAccountProxyIndependent;
    }

    public void setMaxFailedPerAccountProxyIndependent(int maxFailedPerAccountProxyIndependent) {
      this.maxFailedPerAccountProxyIndependent =
          Math.max(1, maxFailedPerAccountProxyIndependent);
    }

    public int getGlobalMaxFailedPerMinute() {
      return globalMaxFailedPerMinute;
    }

    public void setGlobalMaxFailedPerMinute(int globalMaxFailedPerMinute) {
      this.globalMaxFailedPerMinute = Math.max(1, globalMaxFailedPerMinute);
    }

    public Duration getWindow() {
      return window;
    }

    public void setWindow(Duration window) {
      this.window = (window == null || window.isZero() || window.isNegative())
          ? Duration.ofMinutes(1)
          : window;
    }
  }

  public static class RegisterLimits {
    private int maxRequestsPerIp = 5;
    private Duration window = Duration.ofMinutes(15);
    private int globalMaxRequests = 30;
    private Duration globalWindow = Duration.ofMinutes(15);

    public int getMaxRequestsPerIp() {
      return maxRequestsPerIp;
    }

    public void setMaxRequestsPerIp(int maxRequestsPerIp) {
      this.maxRequestsPerIp = Math.max(1, maxRequestsPerIp);
    }

    public Duration getWindow() {
      return window;
    }

    public void setWindow(Duration window) {
      this.window = (window == null || window.isZero() || window.isNegative())
          ? Duration.ofMinutes(15)
          : window;
    }

    public int getGlobalMaxRequests() {
      return globalMaxRequests;
    }

    public void setGlobalMaxRequests(int globalMaxRequests) {
      this.globalMaxRequests = Math.max(1, globalMaxRequests);
    }

    public Duration getGlobalWindow() {
      return globalWindow;
    }

    public void setGlobalWindow(Duration globalWindow) {
      this.globalWindow = (globalWindow == null || globalWindow.isZero() || globalWindow.isNegative())
          ? Duration.ofMinutes(15)
          : globalWindow;
    }
  }

  public static class AssistantLimits {
    private int freeTextPerUserPerMinute = 5;
    private int freeTextPerUserPerDay = 50;
    private int quickQuestionsPerUserPerMinute = 30;

    public int getFreeTextPerUserPerMinute() {
      return freeTextPerUserPerMinute;
    }

    public void setFreeTextPerUserPerMinute(int freeTextPerUserPerMinute) {
      this.freeTextPerUserPerMinute = Math.max(1, freeTextPerUserPerMinute);
    }

    public int getFreeTextPerUserPerDay() {
      return freeTextPerUserPerDay;
    }

    public void setFreeTextPerUserPerDay(int freeTextPerUserPerDay) {
      this.freeTextPerUserPerDay = Math.max(1, freeTextPerUserPerDay);
    }

    public int getQuickQuestionsPerUserPerMinute() {
      return quickQuestionsPerUserPerMinute;
    }

    public void setQuickQuestionsPerUserPerMinute(int quickQuestionsPerUserPerMinute) {
      this.quickQuestionsPerUserPerMinute = Math.max(1, quickQuestionsPerUserPerMinute);
    }
  }

  public static class AuthConcurrencyLimits {
    private int maxInFlight = 2;
    private int maxQueued = 8;
    private Duration acquireTimeout = Duration.ofSeconds(3);

    public int getMaxInFlight() {
      return maxInFlight;
    }

    public void setMaxInFlight(int maxInFlight) {
      this.maxInFlight = Math.max(1, maxInFlight);
    }

    public int getMaxQueued() {
      return maxQueued;
    }

    public void setMaxQueued(int maxQueued) {
      this.maxQueued = Math.max(0, maxQueued);
    }

    public Duration getAcquireTimeout() {
      return acquireTimeout;
    }

    public void setAcquireTimeout(Duration acquireTimeout) {
      this.acquireTimeout = (acquireTimeout == null || acquireTimeout.isNegative())
          ? Duration.ofSeconds(3)
          : acquireTimeout;
    }
  }
}
