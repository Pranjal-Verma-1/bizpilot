package com.bizpilot.security;

import com.bizpilot.user.UserEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public class BizPilotUserDetails implements UserDetails {

  private final UUID userId;
  private final String fullName;
  private final String email;
  private final String passwordHash;

  public BizPilotUserDetails(UserEntity user) {
    this.userId = user.getId();
    this.fullName = user.getFullName();
    this.email = user.getEmail();
    this.passwordHash = user.getPasswordHash();
  }

  public UUID getUserId() {
    return userId;
  }

  public String getFullName() {
    return fullName;
  }

  public String getEmail() {
    return email;
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of(new SimpleGrantedAuthority("ROLE_OWNER"));
  }

  @Override
  public String getPassword() {
    return passwordHash;
  }

  @Override
  public String getUsername() {
    return email;
  }
}
