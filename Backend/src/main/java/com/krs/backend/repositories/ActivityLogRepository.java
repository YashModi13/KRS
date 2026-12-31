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

    @Query("SELECT a.projectId, MAX(a.projectRef) FROM ActivityLog a WHERE a.projectId IS NOT NULL GROUP BY a.projectId ORDER BY MAX(a.projectRef) ASC, a.projectId ASC")
    List<Object[]> findDistinctProjects();

    @Query("SELECT " +
           "COUNT(a), " +
           "COALESCE(SUM(CASE WHEN UPPER(a.action) IN ('CREATE', 'AWARD', 'SUBMIT', 'UPLOAD') THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN UPPER(a.action) IN ('UPDATE', 'STATUS_CHANGE', 'RESTORE') THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN UPPER(a.action) IN ('DELETE', 'ROLLBACK') THEN 1 ELSE 0 END), 0) " +
           "FROM ActivityLog a")
    Object[] summarizeCounts();
}
