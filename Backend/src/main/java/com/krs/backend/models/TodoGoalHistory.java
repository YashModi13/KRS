package com.krs.backend.models;

import com.krs.backend.utils.AppTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "todo_goal_history", schema = "krs_schema")
public class TodoGoalHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workflow_id", nullable = false, length = 80)
    private String workflowId;

    @Column(name = "task_id", nullable = false)
    private Long taskId;

    @Column(name = "step_order")
    private Integer stepOrder;

    @Column(name = "action", nullable = false, length = 40)
    private String action;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "actor_username", length = 150)
    private String actorUsername;

    @Column(name = "target_user_id")
    private Long targetUserId;

    @Column(name = "target_username", length = 150)
    private String targetUsername;

    @Column(name = "instructions", columnDefinition = "TEXT")
    private String instructions;

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = AppTime.nowDateTime();
        }
    }
}
