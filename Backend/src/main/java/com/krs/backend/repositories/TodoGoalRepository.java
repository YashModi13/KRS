package com.krs.backend.repositories;

import com.krs.backend.models.TodoGoal;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface TodoGoalRepository extends JpaRepository<TodoGoal, Long> {
    
    @Query("SELECT t FROM TodoGoal t WHERE t.isActive = true AND (CAST(:targetDate AS date) IS NULL OR t.targetDate = :targetDate) ORDER BY t.isDone ASC, t.priority DESC, t.targetDate ASC")
    List<TodoGoal> findActiveTodos(@Param("targetDate") LocalDate targetDate);

    @Query("SELECT " +
           "COUNT(t), " +
           "COALESCE(SUM(CASE WHEN t.targetDate = :today THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN t.targetDate IS NOT NULL AND t.targetDate < :today THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN t.targetDate IS NULL OR t.targetDate > :today THEN 1 ELSE 0 END), 0) " +
           "FROM TodoGoal t WHERE t.isActive = true AND (t.isDone IS NULL OR t.isDone = false)")
    Object[] summarizePendingTodos(@Param("today") LocalDate today);

    @Query("SELECT t FROM TodoGoal t " +
           "WHERE t.isActive = true AND (t.isDone IS NULL OR t.isDone = false) " +
           "ORDER BY t.targetDate ASC NULLS LAST, t.priority DESC, t.id DESC")
    List<TodoGoal> findPendingTodosBounded(Pageable pageable);
}
