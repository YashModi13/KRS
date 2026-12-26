package com.krs.backend.controllers;

import com.krs.backend.models.User;
import com.krs.backend.models.ThemeMode;
import com.krs.backend.repositories.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
public class UserController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.messages.auth.user-email-required-for-2fa:A valid email address is required to enable 2FA.}")
    private String emailRequiredFor2faMsg;

    public UserController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllUsers(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) Boolean status,
            @RequestParam(required = false) Long roleId,
            @RequestParam(required = false, defaultValue = "id") String sortBy,
            @RequestParam(required = false, defaultValue = "asc") String sortDir) {
        
        int page = offset / limit;
        Long safeRoleId = (roleId == null) ? -1L : roleId;
        
        org.springframework.data.domain.Sort sort = org.springframework.data.domain.Sort.by(
            sortDir.equalsIgnoreCase("desc") ? org.springframework.data.domain.Sort.Direction.DESC : org.springframework.data.domain.Sort.Direction.ASC,
            sortBy
        );
        
        Page<User> userPage = userRepository.searchUsers(username, email, status, safeRoleId, PageRequest.of(page, limit, sort));
        
        Map<String, Object> response = new HashMap<>();
        response.put("data", userPage.getContent());
        response.put("total", userPage.getTotalElements());
        
        return ResponseEntity.ok(response);
    }
    @GetMapping("/check-username")
    @PreAuthorize("@rbac.canAny('USER_MANAGEMENT', 'CREATE', 'USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Boolean> checkUsernameExists(@RequestParam String username, @RequestParam(required = false) Long excludeId) {
        User user = userRepository.findByUsernameIgnoreCase(username);
        boolean exists = user != null && (excludeId == null || !user.getId().equals(excludeId));
        return ResponseEntity.ok(exists);
    }
    
    @GetMapping("/check-email")
    @PreAuthorize("@rbac.canAny('USER_MANAGEMENT', 'CREATE', 'USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Boolean> checkEmailExists(@RequestParam String email, @RequestParam(required = false) Long excludeId) {
        User user = userRepository.findByEmailIgnoreCase(email);
        boolean exists = user != null && (excludeId == null || !user.getId().equals(excludeId));
        return ResponseEntity.ok(exists);
    }

    @PostMapping
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'CREATE')")
    public ResponseEntity<Object> createUser(@RequestBody User userDetails) {
        if (Boolean.TRUE.equals(userDetails.getTwoFactorEnabled())
                && (userDetails.getEmail() == null || userDetails.getEmail().trim().isEmpty())) {
            return ResponseEntity.badRequest().body(Map.of("message", emailRequiredFor2faMsg));
        }
        if (userDetails.getPassword() != null && !userDetails.getPassword().isEmpty()) {
            userDetails.setPassword(passwordEncoder.encode(userDetails.getPassword()));
        }
        if (userDetails.getIsActive() == null) {
            userDetails.setIsActive(true);
        }
        if (userDetails.getTwoFactorEnabled() == null) {
            userDetails.setTwoFactorEnabled(false);
        }
        return ResponseEntity.ok(userRepository.save(userDetails));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Object> updateUser(@PathVariable Long id, @RequestBody User userDetails) {
        return userRepository.findById(id).map(user -> {
            // Only update fields that are explicitly provided (non-null)
            if (userDetails.getUsername() != null && !userDetails.getUsername().isEmpty()) {
                user.setUsername(userDetails.getUsername());
            }
            if (userDetails.getEmail() != null && !userDetails.getEmail().isEmpty()) {
                user.setEmail(userDetails.getEmail());
            }
            if (userDetails.getIsActive() != null) {
                user.setIsActive(userDetails.getIsActive());
            }
            if (userDetails.getTwoFactorEnabled() != null) {
                if (Boolean.TRUE.equals(userDetails.getTwoFactorEnabled())
                        && (user.getEmail() == null || user.getEmail().trim().isEmpty())) {
                    return ResponseEntity.badRequest().body((Object) Map.of("message", emailRequiredFor2faMsg));
                }
                user.setTwoFactorEnabled(userDetails.getTwoFactorEnabled());
            }
            if (userDetails.getRoles() != null && !userDetails.getRoles().isEmpty()) {
                user.setRoles(userDetails.getRoles());
            }
            if (userDetails.getPassword() != null && !userDetails.getPassword().isEmpty()) {
                user.setPassword(passwordEncoder.encode(userDetails.getPassword()));
            }
            if (userDetails.getTheme() != null) {
                user.setTheme(userDetails.getTheme());
            }
            return ResponseEntity.ok((Object) userRepository.save(user));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/theme")
    public ResponseEntity<Map<String, String>> updateUserTheme(@RequestBody Map<String, String> body, java.security.Principal principal) {
        if (principal == null) return ResponseEntity.status(401).build();
        ThemeMode requestedTheme = ThemeMode.fromValue(body.get("theme"));
        User user = userRepository.findUserByUsername(principal.getName());
        if (user != null) {
            user.setTheme(requestedTheme);
            userRepository.save(user);
        }
        Map<String, String> res = new HashMap<>();
        res.put("theme", requestedTheme.getValue());
        return ResponseEntity.ok(res);
    }
}
