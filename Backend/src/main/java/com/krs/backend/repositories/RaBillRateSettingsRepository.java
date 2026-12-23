package com.krs.backend.repositories;

import com.krs.backend.models.RaBillRateSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RaBillRateSettingsRepository extends JpaRepository<RaBillRateSettings, Long> {
}
