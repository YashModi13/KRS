package com.krs.backend.repositories;

import com.krs.backend.models.NotificationModuleRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationModuleRuleRepository extends JpaRepository<NotificationModuleRule, Long> {
    List<NotificationModuleRule> findAllByOrderBySortOrderAscIdAsc();
    List<NotificationModuleRule> findByIsEnabledTrueOrderBySortOrderAscIdAsc();
    Optional<NotificationModuleRule> findByApiPrefix(String apiPrefix);
}
