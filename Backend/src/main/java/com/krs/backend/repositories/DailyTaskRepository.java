package com.krs.backend.repositories;

import com.krs.backend.models.DailyTask;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DailyTaskRepository extends JpaRepository<DailyTask, Long> {
    List<DailyTask> findByProjectId(Long projectId);

    @Query("SELECT COUNT(t) FROM DailyTask t WHERE t.status IS NULL OR t.status = false")
    long countPendingTasks();

    @Query("SELECT t FROM DailyTask t WHERE t.status IS NULL OR t.status = false ORDER BY t.id DESC")
    List<DailyTask> findPendingTasksBounded(Pageable pageable);
}
