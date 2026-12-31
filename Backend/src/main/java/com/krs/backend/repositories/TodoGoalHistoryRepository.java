package com.krs.backend.repositories;

import com.krs.backend.models.TodoGoalHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TodoGoalHistoryRepository extends JpaRepository<TodoGoalHistory, Long> {

    List<TodoGoalHistory> findByWorkflowIdOrderByCreatedAtAscIdAsc(String workflowId);

    List<TodoGoalHistory> findByTaskIdOrderByCreatedAtAscIdAsc(Long taskId);
}
