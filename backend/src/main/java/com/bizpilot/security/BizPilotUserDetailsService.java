package com.bizpilot.security;

import com.bizpilot.user.UserRepository;
import java.util.Locale;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class BizPilotUserDetailsService implements UserDetailsService {

  private final UserRepository userRepository;

  public BizPilotUserDetailsService(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  @Override
  public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
    String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    return userRepository
        .findByEmailIgnoreCase(normalized)
        .map(BizPilotUserDetails::new)
        .orElseThrow(() -> new UsernameNotFoundException("User not found"));
  }
}
