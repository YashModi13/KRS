package com.krs.backend.repositories;

import com.krs.backend.models.ActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long>, JpaSpecificationExecutor<ActivityLog> {

    @Query("SELECT DISTINCT a.moduleLabel FROM ActivityLog a WHERE a.moduleLabel IS NOT NULL ORDER BY a.moduleLabel ASC")
    List<String> findDistinctModules();

    @Query("SELECT DISTINCT a.username FROM ActivityLog a WHERE a.username IS NOT NULL ORDER BY a.username ASC")
    List<String> findDistinctUsers();

    @Query("SELECT DISTINCT a.action FROM ActivityLog a WHERE a.action IS NOT NULL ORDER BY a.action ASC")
    List<String> findDistinctActions();
}
