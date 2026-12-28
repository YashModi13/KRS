package com.krs.backend.models;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.Set;

@Entity
@Table(
        name = "users",
        schema = "krs_schema",
        indexes = {
                @Index(name = "idx_users_reported_to_user_id", columnList = "reported_to_user_id")
        }
)
@Data
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String username;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    private String email;

    private Boolean isActive = true;

    @Column(name = "two_factor_enabled", nullable = false)
    private Boolean twoFactorEnabled = false;

    @Column(name = "reported_to_user_id")
    private Long reportedToUserId;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Transient
    private String reportedToUsername;

    @Transient
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private Boolean updateReportedTo;

    private ThemeMode theme = ThemeMode.LIGHT;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles;
}
