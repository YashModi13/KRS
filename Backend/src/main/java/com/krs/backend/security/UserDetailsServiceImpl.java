package com.krs.backend.security;

import com.krs.backend.models.User;
import com.krs.backend.repositories.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.stream.Collectors;

@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserRepository userRepository;

    public UserDetailsServiceImpl(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        String trimmed = identifier == null ? "" : identifier.trim();
        if (trimmed.isEmpty()) {
            throw new UsernameNotFoundException("User Not Found");
        }

        User user = userRepository.findByUsernameIgnoreCase(trimmed);
        if (user == null) {
            user = userRepository.findByEmailIgnoreCase(trimmed);
        }
        if (user == null) {
            throw new UsernameNotFoundException("User Not Found");
        }

        boolean enabled = !Boolean.FALSE.equals(user.getIsActive());
        return org.springframework.security.core.userdetails.User.withUsername(user.getUsername())
                .password(user.getPassword())
                .authorities(user.getRoles().stream()
                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getName()))
                        .collect(Collectors.toList()))
                .disabled(!enabled)
                .build();
    }
}
