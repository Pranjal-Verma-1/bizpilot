package com.bizpilot.auth;

import com.bizpilot.auth.AuthDtos.AuthSessionResponse;
import com.bizpilot.auth.AuthDtos.LoginRequest;
import com.bizpilot.auth.AuthDtos.RegisterRequest;
import com.bizpilot.auth.AuthDtos.UserSummary;
import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceSummary;
import com.bizpilot.workspace.WorkspaceRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private final UserRepository userRepository;
  private final WorkspaceRepository workspaceRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuthenticationManager authenticationManager;
  private final SecurityContextRepository securityContextRepository;

  public AuthService(
      UserRepository userRepository,
      WorkspaceRepository workspaceRepository,
      PasswordEncoder passwordEncoder,
      AuthenticationManager authenticationManager,
      SecurityContextRepository securityContextRepository) {
    this.userRepository = userRepository;
    this.workspaceRepository = workspaceRepository;
    this.passwordEncoder = passwordEncoder;
    this.authenticationManager = authenticationManager;
    this.securityContextRepository = securityContextRepository;
  }

  @Transactional
  public AuthSessionResponse register(
      RegisterRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
    String normalizedEmail = normalizeEmail(request.email());
    String trimmedName = request.fullName().trim();

    if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
      throw new DuplicateEmailException(
          "An account with this email already exists. Sign in instead.");
    }

    UserEntity saved;
    try {
      UserEntity user =
          new UserEntity(
              UUID.randomUUID(),
              trimmedName,
              normalizedEmail,
              passwordEncoder.encode(request.password()));
      saved = userRepository.saveAndFlush(user);
    } catch (DataIntegrityViolationException ex) {
      throw new DuplicateEmailException(
          "An account with this email already exists. Sign in instead.");
    }

    BizPilotUserDetails principal = new BizPilotUserDetails(saved);
    Authentication auth =
        UsernamePasswordAuthenticationToken.authenticated(
            principal, null, principal.getAuthorities());
    persistSession(auth, httpRequest, httpResponse);

    return new AuthSessionResponse(
        new UserSummary(saved.getId(), saved.getFullName(), saved.getEmail()), null);
  }

  @Transactional(readOnly = true)
  public AuthSessionResponse login(
      LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
    String normalizedEmail = normalizeEmail(request.email());

    Authentication auth;
    try {
      auth =
          authenticationManager.authenticate(
              UsernamePasswordAuthenticationToken.unauthenticated(
                  normalizedEmail, request.password()));
    } catch (AuthenticationException ex) {
      throw new InvalidCredentialsException("Incorrect email or password.");
    }

    if (httpRequest.getSession(false) != null) {
      httpRequest.changeSessionId();
    }
    persistSession(auth, httpRequest, httpResponse);

    BizPilotUserDetails principal = (BizPilotUserDetails) auth.getPrincipal();
    WorkspaceSummary workspace =
        workspaceRepository
            .findByOwnerIdWithOwner(principal.getUserId())
            .map(w -> new WorkspaceSummary(w.getId(), w.getBusinessName(), w.getCreatedAt()))
            .orElse(null);

    return new AuthSessionResponse(
        new UserSummary(principal.getUserId(), principal.getFullName(), principal.getEmail()),
        workspace);
  }

  @Transactional(readOnly = true)
  public AuthSessionResponse currentSession(BizPilotUserDetails principal) {
    WorkspaceSummary workspace =
        workspaceRepository
            .findByOwnerIdWithOwner(principal.getUserId())
            .map(w -> new WorkspaceSummary(w.getId(), w.getBusinessName(), w.getCreatedAt()))
            .orElse(null);

    return new AuthSessionResponse(
        new UserSummary(principal.getUserId(), principal.getFullName(), principal.getEmail()),
        workspace);
  }

  private void persistSession(
      Authentication auth, HttpServletRequest request, HttpServletResponse response) {
    request.getSession(true);
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    SecurityContextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);
  }

  private static String normalizeEmail(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }
}
