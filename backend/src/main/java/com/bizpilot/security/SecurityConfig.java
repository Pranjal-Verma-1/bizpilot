package com.bizpilot.security;

import com.bizpilot.common.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.ForwardedHeaderFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private static final String CSP_POLICY =
      "default-src 'self'; "
          + "script-src 'self'; "
          + "style-src 'self'; "
          + "img-src 'self' data:; "
          + "font-src 'self'; "
          + "connect-src 'self'; "
          + "object-src 'none'; "
          + "base-uri 'self'; "
          + "form-action 'self'; "
          + "frame-ancestors 'none'";

  private final ObjectMapper objectMapper;
  private final List<String> allowedOrigins;
  private final long maxRequestBodyBytes;

  public SecurityConfig(
      ObjectMapper objectMapper,
      @Value("${bizpilot.cors.allowed-origins}") String allowedOriginsCsv,
      @Value("${bizpilot.security.max-request-body-bytes:65536}") long maxRequestBodyBytes) {
    this.objectMapper = objectMapper;
    this.allowedOrigins =
        Arrays.stream(allowedOriginsCsv.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    this.maxRequestBodyBytes = maxRequestBodyBytes;
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12);
  }

  @Bean
  public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration)
      throws Exception {
    return configuration.getAuthenticationManager();
  }

  @Bean
  public SecurityContextRepository securityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(allowedOrigins);
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "X-Requested-With"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
  }

  @Bean
  public FilterRegistrationBean<ClientIpCaptureFilter> clientIpCaptureFilter() {
    FilterRegistrationBean<ClientIpCaptureFilter> registration =
        new FilterRegistrationBean<>(new ClientIpCaptureFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
    return registration;
  }

  @Bean
  @ConditionalOnProperty(name = "server.forward-headers-strategy", havingValue = "framework")
  public FilterRegistrationBean<ForwardedHeaderFilter> forwardedHeaderFilter(
      @Value("${server.tomcat.use-relative-redirects:false}") boolean useRelativeRedirects) {
    ForwardedHeaderFilter filter = new ForwardedHeaderFilter();
    filter.setRelativeRedirects(useRelativeRedirects);
    FilterRegistrationBean<ForwardedHeaderFilter> registration =
        new FilterRegistrationBean<>(filter);
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<RequestSizeLimitFilter> requestSizeLimitFilter() {
    FilterRegistrationBean<RequestSizeLimitFilter> registration =
        new FilterRegistrationBean<>(
            new RequestSizeLimitFilter(maxRequestBodyBytes, objectMapper));
    registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER + 10);
    registration.addUrlPatterns("/api/*");
    return registration;
  }

  @Bean
  @Order(1)
  public SecurityFilterChain demoSecurityFilterChain(HttpSecurity http) throws Exception {
    applyCommonCorsAndHeaders(http);
    http.securityMatcher("/api/demo/**")
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .securityContext(
            context -> context.securityContextRepository(new NullSecurityContextRepository()))
        .requestCache(cache -> cache.requestCache(new NullRequestCache()))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(HttpMethod.GET, "/api/demo/**")
                    .permitAll()
                    .requestMatchers(HttpMethod.HEAD, "/api/demo/**")
                    .permitAll()
                    .anyRequest()
                    .denyAll())
        .exceptionHandling(
            exceptions ->
                exceptions.accessDeniedHandler(
                    (request, response, accessDeniedException) ->
                        writeJsonError(
                            response,
                            HttpStatus.FORBIDDEN,
                            new ApiError(
                                "FORBIDDEN", "Demo workspace is strictly read-only."))));
    return http.build();
  }

  @Bean
  @Order(2)
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    applyCommonCorsAndHeaders(http);
    http.csrf(
            csrf ->
                csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
        .securityContext(
            context -> context.securityContextRepository(securityContextRepository()))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(HttpMethod.GET, "/api/health", "/api/auth/csrf")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/logout")
                    .permitAll()
                    .requestMatchers("/api/**")
                    .authenticated()
                    .anyRequest()
                    .permitAll())
        .exceptionHandling(
            exceptions ->
                exceptions
                    .authenticationEntryPoint(
                        (request, response, authException) -> {
                          boolean hadExpiredSession =
                              request.getRequestedSessionId() != null
                                  && !request.isRequestedSessionIdValid();
                          ApiError error =
                              hadExpiredSession
                                  ? new ApiError(
                                      "SESSION_EXPIRED",
                                      "Your session has expired. Please sign in again.")
                                  : new ApiError("UNAUTHENTICATED", "Please sign in to continue.");
                          writeJsonError(response, HttpStatus.UNAUTHORIZED, error);
                        })
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) -> {
                          ApiError error =
                              accessDeniedException instanceof CsrfException
                                  ? new ApiError(
                                      "CSRF_INVALID",
                                      "Security token missing or expired. Please refresh and try again.")
                                  : new ApiError(
                                      "FORBIDDEN", "You do not have access to this resource.");
                          writeJsonError(response, HttpStatus.FORBIDDEN, error);
                        }));

    return http.build();
  }

  private void applyCommonCorsAndHeaders(HttpSecurity http) throws Exception {
    http.cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .headers(
            headers ->
                headers
                    .contentSecurityPolicy(csp -> csp.policyDirectives(CSP_POLICY))
                    .contentTypeOptions(Customizer.withDefaults())
                    .frameOptions(frame -> frame.deny())
                    .referrerPolicy(
                        referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .permissionsPolicyHeader(
                        permissions ->
                            permissions.policy(
                                "camera=(), microphone=(), geolocation=(), payment=()"))
                    .httpStrictTransportSecurity(
                        hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000)));
  }

  private void writeJsonError(HttpServletResponse response, HttpStatus status, ApiError body)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(response.getWriter(), body);
  }

  static final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {
    private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
    private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

    @Override
    public void handle(
        HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
      this.xor.handle(request, response, csrfToken);
      csrfToken.get();
    }

    @Override
    public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
      String headerValue = request.getHeader(csrfToken.getHeaderName());
      return (StringUtils.hasText(headerValue) ? this.plain : this.xor)
          .resolveCsrfTokenValue(request, csrfToken);
    }
  }
}
