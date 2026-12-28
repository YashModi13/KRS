package com.krs.backend.repositories;

import com.krs.backend.models.DbBackupConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DbBackupConfigRepository extends JpaRepository<DbBackupConfig, Long> {
}
