package com.krs.backend.controllers;

import com.krs.backend.models.TodoGoal;
import com.krs.backend.models.TodoGoalHistory;
import com.krs.backend.models.User;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.services.TodoGoalService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/todos")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
public class TodoGoalController {

    private final TodoGoalService todoGoalService;
    private final UserRepository userRepository;

    public TodoGoalController(TodoGoalService todoGoalService, UserRepository userRepository) {
        this.todoGoalService = todoGoalService;
        this.userRepository = userRepository;
    }

    private User getCurrentUser() {
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (principal instanceof UserDetails details) {
            return userRepository.findUserByUsername(details.getUsername());
        }
        return null;
    }

    @GetMapping
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'VIEW')")
    public ResponseEntity<List<TodoGoal>> getActiveTodos(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(todoGoalService.getVisibleTodos(getCurrentUser(), date));
    }

    @GetMapping("/assignable-users")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'VIEW')")
    public ResponseEntity<List<Map<String, Object>>> getAssignableUsers() {
        return ResponseEntity.ok(todoGoalService.getAssignableUsers());
    }

    @GetMapping("/workflow/{workflowId}/history")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getWorkflowHistory(@PathVariable String workflowId) {
        List<TodoGoal> steps = todoGoalService.getWorkflowSteps(workflowId);
        List<TodoGoalHistory> history = todoGoalService.getWorkflowHistory(workflowId);
        return ResponseEntity.ok(Map.of("steps", steps, "history", history));
    }

    @PostMapping
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'CREATE')")
    public ResponseEntity<Object> createTodo(@RequestBody Map<String, Object> payload) {
        try {
            TodoGoal todo = mapTodoPayload(payload);
            return ResponseEntity.ok(todoGoalService.createTodo(todo, getCurrentUser(), payload));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'EDIT')")
    public ResponseEntity<Object> updateTodo(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            TodoGoal details = mapTodoPayload(payload);
            return ResponseEntity.ok(todoGoalService.updateTodo(id, details, getCurrentUser(), payload));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'EDIT')")
    public ResponseEntity<Object> updateStatus(@PathVariable Long id, @RequestBody Map<String, String> payload) {
        try {
            String status = payload != null ? payload.get("status") : "Pending";
            String note = payload != null ? payload.get("note") : null;
            return ResponseEntity.ok(todoGoalService.changeStatus(id, status, note, getCurrentUser()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/{id}/toggle-done")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'EDIT')")
    public ResponseEntity<Object> toggleDone(@PathVariable Long id, @RequestBody(required = false) Map<String, String> payload) {
        try {
            String doneNote = payload != null ? payload.get("doneNote") : null;
            return ResponseEntity.ok(todoGoalService.toggleDone(id, doneNote, getCurrentUser()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/{id}/next-task")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'EDIT')")
    public ResponseEntity<Object> addNextTask(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            return ResponseEntity.ok(todoGoalService.scheduleNextTask(id, payload, getCurrentUser()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/{id}/unlock")
    @PreAuthorize("@rbac.canAny('DAILY_TASKS', 'EDIT', 'USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Object> unlockStep(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(todoGoalService.unlockStep(id, getCurrentUser()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.canAny('DASHBOARD', 'VIEW', 'DAILY_TASKS', 'DELETE')")
    public ResponseEntity<Object> deleteTodo(@PathVariable Long id) {
        try {
            todoGoalService.softDelete(id, getCurrentUser());
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    private TodoGoal mapTodoPayload(Map<String, Object> payload) {
        TodoGoal todo = new TodoGoal();
        if (payload == null) {
            return todo;
        }
        if (payload.get("taskDescription") != null) {
            todo.setTaskDescription(String.valueOf(payload.get("taskDescription")));
        }
        if (payload.get("priority") != null) {
            String p = String.valueOf(payload.get("priority")).trim().toUpperCase();
            if (!p.isEmpty()) {
                todo.setPriority(TodoGoal.Priority.valueOf(p));
            }
        }
        if (payload.get("targetDate") != null) {
            String d = String.valueOf(payload.get("targetDate")).trim();
            if (!d.isEmpty() && !"null".equalsIgnoreCase(d)) {
                todo.setTargetDate(LocalDate.parse(d.substring(0, Math.min(10, d.length()))));
            }
        }
        if (payload.get("isDone") instanceof Boolean done) {
            todo.setIsDone(done);
        }
        if (payload.get("taskStatus") != null) {
            todo.setTaskStatus(String.valueOf(payload.get("taskStatus")));
        }
        if (payload.get("instructions") != null) {
            todo.setInstructions(String.valueOf(payload.get("instructions")));
        }
        if (payload.get("nextInstructions") != null) {
            todo.setNextInstructions(String.valueOf(payload.get("nextInstructions")));
        }
        if (payload.get("nextPriority") != null) {
            todo.setNextPriority(String.valueOf(payload.get("nextPriority")));
        }
        if (payload.get("nextTargetDate") != null) {
            String nd = String.valueOf(payload.get("nextTargetDate")).trim();
            if (!nd.isEmpty() && !"null".equalsIgnoreCase(nd)) {
                todo.setNextTargetDate(LocalDate.parse(nd.substring(0, Math.min(10, nd.length()))));
            }
        }
        if (payload.get("projectId") != null) {
            try {
                todo.setProjectId(Long.parseLong(String.valueOf(payload.get("projectId"))));
            } catch (NumberFormatException ignored) {
                // Leave projectId null if non-numeric
            }
        }
        return todo;
    }
}
