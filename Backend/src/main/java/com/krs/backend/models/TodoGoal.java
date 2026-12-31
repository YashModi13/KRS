package com.krs.backend.models;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(name = "todo_goals", schema = "krs_schema")
@Data
public class TodoGoal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_description", columnDefinition = "TEXT", nullable = false)
    private String taskDescription;

    public enum Priority {
        HIGH, MEDIUM, LOW
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private Priority priority;

    @Column(name = "target_date")
    private LocalDate targetDate;

    @Column(name = "is_done")
    private Boolean isDone = false;
    
    @Column(name = "done_note", columnDefinition = "TEXT")
    private String doneNote;

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    @Column(name = "done_date")
    private LocalDateTime doneDate;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "done_by")
    private User doneBy;

    // --- List 6: User assignment, workflow chaining, and step tracking ---
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "assigned_to_user_id")
    private User assignedTo;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "assigned_by_user_id")
    private User assignedBy;

    @Column(name = "task_status", length = 30)
    private String taskStatus = "Pending";

    @Column(name = "workflow_id", length = 80)
    private String workflowId;

    @Column(name = "step_order")
    private Integer stepOrder = 1;

    @Column(name = "parent_task_id")
    private Long parentTaskId;

    @Column(name = "is_unlocked")
    private Boolean isUnlocked = true;

    @Column(name = "instructions", columnDefinition = "TEXT")
    private String instructions;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "next_assigned_to_user_id")
    private User nextAssignedTo;

    @Column(name = "next_instructions", columnDefinition = "TEXT")
    private String nextInstructions;

    @Column(name = "next_priority", length = 50)
    private String nextPriority;

    @Column(name = "next_target_date")
    private LocalDate nextTargetDate;

    @Column(name = "project_id")
    private Long projectId;

    @Transient
    private String overallWorkflowStatus;

    @Transient
    private String currentWorkflowUser;

    @Transient
    private Integer totalWorkflowSteps;

    @PrePersist
    protected void onCreate() {
        ZoneId zone = ZoneId.systemDefault();
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now(zone);
        }
        if (this.updatedAt == null) {
            this.updatedAt = LocalDateTime.now(zone);
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now(ZoneId.systemDefault());
    }
}
