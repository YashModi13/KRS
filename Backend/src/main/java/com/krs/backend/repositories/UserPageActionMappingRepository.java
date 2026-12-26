package com.krs.backend.repositories;

import com.krs.backend.models.UserPageActionMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

import java.util.Optional;

public interface UserPageActionMappingRepository extends JpaRepository<UserPageActionMapping, Long> {
    List<UserPageActionMapping> findByUserId(Long userId);
    Optional<UserPageActionMapping> findByUserIdAndPageActionId(Long userId, Long pageActionId);
}
