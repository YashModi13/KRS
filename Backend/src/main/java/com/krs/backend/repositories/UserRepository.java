package com.krs.backend.repositories;

import com.krs.backend.models.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<String> findByUsername(String username);
    User findUserByUsername(String username);
    User findByEmail(String email);
    User findByUsernameIgnoreCase(String username);
    User findByEmailIgnoreCase(String email);

    @Query("SELECT COUNT(u), COALESCE(SUM(CASE WHEN u.isActive = false THEN 0 ELSE 1 END), 0) FROM User u")
    Object[] summarizeUsers();

    @Query("SELECT r.name, COUNT(DISTINCT u.id) FROM User u JOIN u.roles r GROUP BY r.name ORDER BY r.name ASC")
    List<Object[]> countUsersByRole();

    @Query("SELECT u FROM User u WHERE " +
           "(:username IS NULL OR LOWER(u.username) LIKE LOWER(CONCAT('%', CAST(:username AS string), '%'))) AND " +
           "(:email IS NULL OR LOWER(u.email) LIKE LOWER(CONCAT('%', CAST(:email AS string), '%'))) AND " +
           "(:status IS NULL OR u.isActive = :status) AND " +
           "(:roleId = -1L OR :roleId IN (SELECT r.id FROM u.roles r)) AND " +
           "(:reportedToUserId = -1L OR u.reportedToUserId = :reportedToUserId)")
    Page<User> searchUsers(@Param("username") String username,
                           @Param("email") String email,
                           @Param("status") Boolean status,
                           @Param("roleId") Long roleId,
                           @Param("reportedToUserId") Long reportedToUserId,
                           Pageable pageable);
}
