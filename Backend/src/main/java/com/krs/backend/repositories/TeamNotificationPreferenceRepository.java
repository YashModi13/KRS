package com.krs.backend.repositories;

import com.krs.backend.models.TeamNotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeamNotificationPreferenceRepository extends JpaRepository<TeamNotificationPreference, Long> {
    List<TeamNotificationPreference> findByManagerUserId(Long managerUserId);
    List<TeamNotificationPreference> findByManagerUserIdAndMemberUserId(Long managerUserId, Long memberUserId);
    void deleteByManagerUserIdAndMemberUserId(Long managerUserId, Long memberUserId);
}
