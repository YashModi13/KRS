package com.krs.backend.services;

import com.krs.backend.models.TodoGoal;
import com.krs.backend.models.TodoGoalHistory;
import com.krs.backend.models.User;
import com.krs.backend.repositories.TodoGoalHistoryRepository;
import com.krs.backend.repositories.TodoGoalRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.utils.AppTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class TodoGoalService {

    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_IN_PROGRESS = "In Progress";
    public static final String STATUS_COMPLETED = "Completed";
    public static final String STATUS_WAITING = "Waiting";

    private final TodoGoalRepository todoGoalRepository;
    private final TodoGoalHistoryRepository historyRepository;
    private final UserRepository userRepository;

    public TodoGoalService(
            TodoGoalRepository todoGoalRepository,
            TodoGoalHistoryRepository historyRepository,
            UserRepository userRepository
    ) {
        this.todoGoalRepository = todoGoalRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<TodoGoal> getVisibleTodos(User currentUser, LocalDate targetDate) {
        boolean isAdmin = isAdminUser(currentUser);
        List<TodoGoal> list = isAdmin
                ? todoGoalRepository.findActiveTodos(targetDate)
                : todoGoalRepository.findActiveTodosForUser(currentUser != null ? currentUser.getId() : -1L, targetDate);
        enrichWorkflowMetadata(list);
        return list;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAssignableUsers() {
        return userRepository.findAll().stream()
                .filter(u -> u.getIsActive() == null || Boolean.TRUE.equals(u.getIsActive()))
                .map(u -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", u.getId());
                    m.put("username", u.getUsername());
                    m.put("email", u.getEmail());
                    return m;
                })
                .toList();
    }

    @Transactional
    public TodoGoal createTodo(TodoGoal incoming, User currentUser, Map<String, Object> rawPayload) {
        LocalDateTime now = AppTime.nowDateTime();
        incoming.setId(null);
        incoming.setCreatedBy(currentUser);
        incoming.setAssignedBy(currentUser);
        incoming.setUpdatedBy(currentUser);
        incoming.setCreatedAt(now);
        incoming.setUpdatedAt(now);
        incoming.setIsActive(true);
        incoming.setIsDone(false);
        incoming.setTaskStatus(STATUS_PENDING);
        incoming.setIsUnlocked(true);
        if (incoming.getPriority() == null) {
            incoming.setPriority(TodoGoal.Priority.MEDIUM);
        }
        if (incoming.getWorkflowId() == null || incoming.getWorkflowId().isBlank()) {
            incoming.setWorkflowId("WF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ENGLISH));
        }
        if (incoming.getStepOrder() == null || incoming.getStepOrder() < 1) {
            incoming.setStepOrder(1);
        }

        User assignee = resolveUserFromPayload(rawPayload, "assignedToUserId", "assignedTo");
        if (assignee == null) {
            assignee = incoming.getAssignedTo() != null && incoming.getAssignedTo().getId() != null
                    ? userRepository.findById(incoming.getAssignedTo().getId()).orElse(currentUser)
                    : currentUser;
        }
        incoming.setAssignedTo(assignee);

        User nextAssignee = resolveUserFromPayload(rawPayload, "nextAssignedToUserId", "nextAssignedTo");
        if (nextAssignee != null) {
            incoming.setNextAssignedTo(nextAssignee);
        }

        TodoGoal saved = todoGoalRepository.save(incoming);
        recordHistory(saved, "CREATED", currentUser, saved.getAssignedTo(), saved.getInstructions(), saved.getTaskDescription());

        if (saved.getNextAssignedTo() != null && hasText(saved.getNextInstructions())) {
            createNextStepPlaceholder(saved, currentUser);
        }
        enrichWorkflowMetadata(List.of(saved));
        return saved;
    }

    @Transactional
    public TodoGoal updateTodo(Long id, TodoGoal details, User currentUser, Map<String, Object> rawPayload) {
        TodoGoal todo = todoGoalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Task not found."));
        assertCanManageTask(todo, currentUser);

        if (details.getTaskDescription() != null) {
            todo.setTaskDescription(details.getTaskDescription());
        }
        if (details.getPriority() != null) {
            todo.setPriority(details.getPriority());
        }
        if (details.getTargetDate() != null) {
            todo.setTargetDate(details.getTargetDate());
        }
        if (details.getInstructions() != null) {
            todo.setInstructions(details.getInstructions());
        }
        if (details.getProjectId() != null) {
            todo.setProjectId(details.getProjectId());
        }

        User newAssignee = resolveUserFromPayload(rawPayload, "assignedToUserId", "assignedTo");
        if (newAssignee != null && (todo.getAssignedTo() == null || !newAssignee.getId().equals(todo.getAssignedTo().getId()))) {
            todo.setAssignedTo(newAssignee);
            todo.setAssignedBy(currentUser);
            recordHistory(todo, "REASSIGNED", currentUser, newAssignee, todo.getInstructions(), "Assigned to " + newAssignee.getUsername());
        }

        User nextAssignee = resolveUserFromPayload(rawPayload, "nextAssignedToUserId", "nextAssignedTo");
        if (rawPayload != null && rawPayload.containsKey("nextAssignedToUserId")) {
            todo.setNextAssignedTo(nextAssignee);
        }
        if (details.getNextInstructions() != null) {
            todo.setNextInstructions(details.getNextInstructions());
        }
        if (details.getNextPriority() != null) {
            todo.setNextPriority(details.getNextPriority());
        }
        if (details.getNextTargetDate() != null) {
            todo.setNextTargetDate(details.getNextTargetDate());
        }

        if (details.getTaskStatus() != null && !details.getTaskStatus().isBlank()) {
            applyStatusTransition(todo, details.getTaskStatus(), currentUser, null);
        }

        todo.setUpdatedAt(AppTime.nowDateTime());
        todo.setUpdatedBy(currentUser);
        TodoGoal saved = todoGoalRepository.save(todo);
        enrichWorkflowMetadata(List.of(saved));
        return saved;
    }

    @Transactional
    public TodoGoal changeStatus(Long id, String targetStatus, String note, User currentUser) {
        TodoGoal todo = todoGoalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Task not found."));
        assertCanManageTask(todo, currentUser);
        if (Boolean.FALSE.equals(todo.getIsUnlocked()) && !isAdminUser(currentUser)) {
            throw new IllegalArgumentException("This step is waiting for the previous step to be completed.");
        }
        applyStatusTransition(todo, targetStatus, currentUser, note);
        todo.setUpdatedAt(AppTime.nowDateTime());
        todo.setUpdatedBy(currentUser);
        TodoGoal saved = todoGoalRepository.save(todo);
        enrichWorkflowMetadata(List.of(saved));
        return saved;
    }

    @Transactional
    public TodoGoal toggleDone(Long id, String doneNote, User currentUser) {
        TodoGoal todo = todoGoalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Task not found."));
        assertCanManageTask(todo, currentUser);
        String next = Boolean.TRUE.equals(todo.getIsDone()) ? STATUS_PENDING : STATUS_COMPLETED;
        return changeStatus(id, next, doneNote, currentUser);
    }

    @Transactional
    public TodoGoal scheduleNextTask(Long parentTaskId, Map<String, Object> payload, User currentUser) {
        TodoGoal parent = todoGoalRepository.findById(parentTaskId)
                .orElseThrow(() -> new IllegalArgumentException("Parent task not found."));
        assertCanManageTask(parent, currentUser);

        User nextUser = resolveUserFromPayload(payload, "nextAssignedToUserId", "assignedToUserId");
        if (nextUser == null) {
            throw new IllegalArgumentException("Please select the next user for the handoff task.");
        }
        String instructions = payload != null && payload.get("instructions") != null
                ? String.valueOf(payload.get("instructions")).trim()
                : "";
        if (instructions.isEmpty()) {
            throw new IllegalArgumentException("Instructions are required for the next task.");
        }
        String priorityStr = payload.get("priority") != null ? String.valueOf(payload.get("priority")) : "MEDIUM";
        TodoGoal.Priority priority = parsePriority(priorityStr);
        LocalDate targetDate = parseDate(payload.get("targetDate"));

        parent.setNextAssignedTo(nextUser);
        parent.setNextInstructions(instructions);
        parent.setNextPriority(priority.name());
        parent.setNextTargetDate(targetDate);
        parent.setUpdatedAt(AppTime.nowDateTime());
        parent.setUpdatedBy(currentUser);
        todoGoalRepository.save(parent);

        TodoGoal child = createNextStepPlaceholder(parent, currentUser);
        enrichWorkflowMetadata(List.of(child));
        return child;
    }

    @Transactional
    public TodoGoal unlockStep(Long id, User currentUser) {
        if (!isAdminUser(currentUser)) {
            throw new IllegalArgumentException("Only authorised administrators can start a waiting step early.");
        }
        TodoGoal todo = todoGoalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Task not found."));
        todo.setIsUnlocked(true);
        todo.setTaskStatus(STATUS_PENDING);
        todo.setUpdatedAt(AppTime.nowDateTime());
        todo.setUpdatedBy(currentUser);
        TodoGoal saved = todoGoalRepository.save(todo);
        recordHistory(saved, "UNLOCKED_EARLY", currentUser, saved.getAssignedTo(), saved.getInstructions(), "Unlocked early by " + currentUser.getUsername());
        enrichWorkflowMetadata(List.of(saved));
        return saved;
    }

    @Transactional
    public void softDelete(Long id, User currentUser) {
        TodoGoal todo = todoGoalRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Task not found."));
        assertCanManageTask(todo, currentUser);
        todo.setIsActive(false);
        todo.setUpdatedAt(AppTime.nowDateTime());
        todo.setUpdatedBy(currentUser);
        todoGoalRepository.save(todo);
        recordHistory(todo, "DELETED", currentUser, todo.getAssignedTo(), null, "Task deactivated");
    }

    @Transactional(readOnly = true)
    public List<TodoGoalHistory> getWorkflowHistory(String workflowId) {
        return historyRepository.findByWorkflowIdOrderByCreatedAtAscIdAsc(workflowId);
    }

    @Transactional(readOnly = true)
    public List<TodoGoal> getWorkflowSteps(String workflowId) {
        List<TodoGoal> steps = todoGoalRepository.findByWorkflowIdOrderByStepOrderAscIdAsc(workflowId);
        enrichWorkflowMetadata(steps);
        return steps;
    }

    private TodoGoal createNextStepPlaceholder(TodoGoal parent, User actor) {
        List<TodoGoal> existingChildren = todoGoalRepository.findByParentTaskIdOrderByIdAsc(parent.getId());
        if (!existingChildren.isEmpty()) {
            return existingChildren.get(0);
        }
        boolean parentDone = Boolean.TRUE.equals(parent.getIsDone()) || STATUS_COMPLETED.equalsIgnoreCase(parent.getTaskStatus());
        TodoGoal next = new TodoGoal();
        next.setTaskDescription(parent.getNextInstructions());
        next.setInstructions(parent.getNextInstructions());
        next.setPriority(parsePriority(parent.getNextPriority()));
        next.setTargetDate(parent.getNextTargetDate());
        next.setCreatedBy(actor);
        next.setAssignedBy(actor);
        next.setAssignedTo(parent.getNextAssignedTo());
        next.setWorkflowId(parent.getWorkflowId() != null ? parent.getWorkflowId() : "WF-" + parent.getId());
        next.setStepOrder((parent.getStepOrder() != null ? parent.getStepOrder() : 1) + 1);
        next.setParentTaskId(parent.getId());
        next.setProjectId(parent.getProjectId());
        next.setIsActive(true);
        next.setIsDone(false);
        next.setIsUnlocked(parentDone);
        next.setTaskStatus(parentDone ? STATUS_PENDING : STATUS_WAITING);
        next.setCreatedAt(AppTime.nowDateTime());
        next.setUpdatedAt(AppTime.nowDateTime());
        next.setUpdatedBy(actor);

        TodoGoal savedNext = todoGoalRepository.save(next);
        recordHistory(
                savedNext,
                parentDone ? "ACTIVATED" : "QUEUED_NEXT_STEP",
                actor,
                savedNext.getAssignedTo(),
                savedNext.getInstructions(),
                parentDone ? "Activated for " + savedNext.getAssignedTo().getUsername() : "Waiting for Step " + parent.getStepOrder()
        );
        return savedNext;
    }

    private void applyStatusTransition(TodoGoal todo, String statusRaw, User actor, String note) {
        String normalized = normalizeStatus(statusRaw);
        if (STATUS_COMPLETED.equals(normalized)) {
            todo.setTaskStatus(STATUS_COMPLETED);
            todo.setIsDone(true);
            todo.setDoneDate(AppTime.nowDateTime());
            todo.setDoneBy(actor);
            if (hasText(note)) {
                todo.setDoneNote(note.trim());
            }
            recordHistory(todo, "COMPLETED", actor, todo.getAssignedTo(), todo.getInstructions(), note);
            activateNextSteps(todo, actor);
        } else if (STATUS_IN_PROGRESS.equals(normalized)) {
            todo.setTaskStatus(STATUS_IN_PROGRESS);
            todo.setIsDone(false);
            todo.setDoneDate(null);
            todo.setDoneBy(null);
            recordHistory(todo, "IN_PROGRESS", actor, todo.getAssignedTo(), todo.getInstructions(), note);
        } else {
            todo.setTaskStatus(STATUS_PENDING);
            todo.setIsDone(false);
            todo.setDoneDate(null);
            todo.setDoneBy(null);
            todo.setDoneNote(null);
            recordHistory(todo, "REOPENED", actor, todo.getAssignedTo(), todo.getInstructions(), note);
        }
    }

    private void activateNextSteps(TodoGoal completedTask, User actor) {
        List<TodoGoal> children = todoGoalRepository.findByParentTaskIdOrderByIdAsc(completedTask.getId());
        if (children.isEmpty() && completedTask.getNextAssignedTo() != null && hasText(completedTask.getNextInstructions())) {
            createNextStepPlaceholder(completedTask, actor);
            return;
        }
        for (TodoGoal child : children) {
            if (Boolean.FALSE.equals(child.getIsUnlocked()) && Boolean.TRUE.equals(child.getIsActive())) {
                child.setIsUnlocked(true);
                child.setTaskStatus(STATUS_PENDING);
                child.setUpdatedAt(AppTime.nowDateTime());
                child.setUpdatedBy(actor);
                todoGoalRepository.save(child);
                recordHistory(
                        child,
                        "HANDED_OFF",
                        actor,
                        child.getAssignedTo(),
                        child.getInstructions(),
                        "Automatically unlocked after Step " + completedTask.getStepOrder() + " was completed"
                );
            }
        }
    }

    private void enrichWorkflowMetadata(List<TodoGoal> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return;
        }
        Map<String, List<TodoGoal>> cache = new LinkedHashMap<>();
        for (TodoGoal t : tasks) {
            if (!hasText(t.getWorkflowId())) {
                t.setOverallWorkflowStatus(t.getTaskStatus());
                t.setCurrentWorkflowUser(t.getAssignedTo() != null ? t.getAssignedTo().getUsername() : null);
                t.setTotalWorkflowSteps(1);
                continue;
            }
            List<TodoGoal> steps = cache.computeIfAbsent(
                    t.getWorkflowId(),
                    todoGoalRepository::findByWorkflowIdOrderByStepOrderAscIdAsc
            );
            List<TodoGoal> activeSteps = steps.stream().filter(s -> !Boolean.FALSE.equals(s.getIsActive())).toList();
            t.setTotalWorkflowSteps(activeSteps.size());

            TodoGoal currentActive = activeSteps.stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getIsDone()) && !Boolean.FALSE.equals(s.getIsUnlocked()))
                    .findFirst()
                    .orElse(null);

            if (currentActive != null) {
                t.setOverallWorkflowStatus("In Progress — Step " + currentActive.getStepOrder() + " of " + activeSteps.size());
                t.setCurrentWorkflowUser(currentActive.getAssignedTo() != null ? currentActive.getAssignedTo().getUsername() : null);
            } else {
                boolean allDone = !activeSteps.isEmpty() && activeSteps.stream().allMatch(s -> Boolean.TRUE.equals(s.getIsDone()));
                t.setOverallWorkflowStatus(allDone ? "Completed" : "Waiting");
                t.setCurrentWorkflowUser(allDone ? "Finished" : null);
            }
        }
    }

    private void recordHistory(TodoGoal task, String action, User actor, User target, String instructions, String note) {
        TodoGoalHistory h = TodoGoalHistory.builder()
                .workflowId(task.getWorkflowId() != null ? task.getWorkflowId() : "WF-" + task.getId())
                .taskId(task.getId())
                .stepOrder(task.getStepOrder())
                .action(action)
                .actorUserId(actor != null ? actor.getId() : null)
                .actorUsername(actor != null ? actor.getUsername() : "System")
                .targetUserId(target != null ? target.getId() : null)
                .targetUsername(target != null ? target.getUsername() : null)
                .instructions(instructions)
                .note(note)
                .createdAt(AppTime.nowDateTime())
                .build();
        historyRepository.save(h);
    }

    private void assertCanManageTask(TodoGoal task, User user) {
        if (isAdminUser(user)) {
            return;
        }
        if (user == null) {
            throw new IllegalArgumentException("You must be signed in to update tasks.");
        }
        boolean isAssignee = task.getAssignedTo() != null && user.getId().equals(task.getAssignedTo().getId());
        boolean isCreator = task.getCreatedBy() != null && user.getId().equals(task.getCreatedBy().getId());
        boolean isAssigner = task.getAssignedBy() != null && user.getId().equals(task.getAssignedBy().getId());
        if (!isAssignee && !isCreator && !isAssigner) {
            throw new IllegalArgumentException("Only the assigned user or an administrator can modify this task.");
        }
    }

    public boolean isAdminUser(User user) {
        if (user == null || user.getRoles() == null) {
            return false;
        }
        return user.getRoles().stream().anyMatch(r -> {
            String name = r.getName() != null ? r.getName().toUpperCase(Locale.ENGLISH) : "";
            return name.contains("SUPER_ADMIN") || name.equals("ADMIN") || name.equals("ROLE_ADMIN");
        });
    }

    private User resolveUserFromPayload(Map<String, Object> payload, String idKey, String fallbackKey) {
        if (payload == null) {
            return null;
        }
        Object rawId = payload.get(idKey);
        if (rawId == null && fallbackKey != null) {
            Object fallback = payload.get(fallbackKey);
            if (fallback instanceof Map<?, ?> map && map.get("id") != null) {
                rawId = map.get("id");
            }
        }
        if (rawId == null) {
            return null;
        }
        try {
            long uid = Long.parseLong(String.valueOf(rawId).trim());
            return userRepository.findById(uid).orElse(null);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private TodoGoal.Priority parsePriority(String raw) {
        if (!hasText(raw)) {
            return TodoGoal.Priority.MEDIUM;
        }
        try {
            return TodoGoal.Priority.valueOf(raw.trim().toUpperCase(Locale.ENGLISH));
        } catch (IllegalArgumentException ignored) {
            return TodoGoal.Priority.MEDIUM;
        }
    }

    private String normalizeStatus(String raw) {
        if (!hasText(raw)) {
            return STATUS_PENDING;
        }
        String s = raw.trim().toUpperCase(Locale.ENGLISH);
        if (s.contains("COMPLET") || s.equals("DONE")) {
            return STATUS_COMPLETED;
        }
        if (s.contains("PROGRESS")) {
            return STATUS_IN_PROGRESS;
        }
        return STATUS_PENDING;
    }

    private LocalDate parseDate(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        return LocalDate.parse(s.substring(0, Math.min(10, s.length())));
    }

    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
