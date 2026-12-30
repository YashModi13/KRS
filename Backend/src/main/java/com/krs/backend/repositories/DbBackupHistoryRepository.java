package com.krs.backend.repositories;

import com.krs.backend.models.DbBackupHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DbBackupHistoryRepository extends JpaRepository<DbBackupHistory, Long> {
    List<DbBackupHistory> findAllByOrderByCreatedAtDescIdDesc();
    DbBackupHistory findFirstByOrderByCreatedAtDescIdDesc();
}
