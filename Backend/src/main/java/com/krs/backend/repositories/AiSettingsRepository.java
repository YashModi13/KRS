package com.krs.backend.repositories;

import com.krs.backend.models.AiSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiSettingsRepository extends JpaRepository<AiSettings, Long> {
}
