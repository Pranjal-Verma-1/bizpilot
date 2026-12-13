package com.bizpilot.auth;

import com.bizpilot.auth.AuthDtos.AuthSessionResponse;
import com.bizpilot.auth.AuthDtos.LoginRequest;
import com.bizpilot.auth.AuthDtos.RegisterRequest;
import com.bizpilot.security.BizPilotUserDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

  private final AuthService authService;
  private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  @GetMapping("/csrf")
  public Map<String, String> csrf(CsrfToken token) {
    return Map.of("token", token.getToken());
  }

  @PostMapping("/register")
  public ResponseEntity<AuthSessionResponse> register(
      @Valid @RequestBody RegisterRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    AuthSessionResponse session = authService.register(request, httpRequest, httpResponse);
    return ResponseEntity.status(HttpStatus.CREATED).body(session);
  }

  @PostMapping("/login")
  public ResponseEntity<AuthSessionResponse> login(
      @Valid @RequestBody LoginRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    return ResponseEntity.ok(authService.login(request, httpRequest, httpResponse));
  }

  @PostMapping("/logout")
  public ResponseEntity<Map<String, String>> logout(
      Authentication authentication,
      HttpServletRequest httpRequest,
      HttpServletResponse httpResponse) {
    logoutHandler.logout(httpRequest, httpResponse, authentication);
    return ResponseEntity.ok(Map.of("message", "Signed out."));
  }

  @GetMapping("/me")
  public ResponseEntity<AuthSessionResponse> me(
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(authService.currentSession(principal));
  }
}
