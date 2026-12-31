import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
  TodoService,
  TodoGoal,
  TodoAssignableUser,
  TodoGoalHistoryEntry
} from '../../services/todo.service';
import { PermissionService } from '../../services/permission.service';
import { ToastService } from '../../services/toast.service';
import { Constants } from '../../utils/constant';
import { formatIstDateTime, getTodayIstIso } from '../../utils/date-time.util';

@Component({
  selector: 'app-daily-tasks',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './daily-tasks.component.html',
  styleUrl: './daily-tasks.component.css'
})
export class DailyTasksComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private readonly toastService = inject(ToastService);
  private wsSub?: Subscription;

  todos: TodoGoal[] = [];
  assignableUsers: TodoAssignableUser[] = [];
  newTodo: TodoGoal = { taskDescription: '', priority: 'MEDIUM', targetDate: '', assignedToUserId: null, instructions: '' };
  newTodoDate: string = getTodayIstIso();
  currentDateStr: string = getTodayIstIso();

  // Optional inline next task on create
  enableNextOnCreate = false;
  createNextUserId: number | null = null;
  createNextInstructions = '';
  createNextPriority = 'MEDIUM';
  createNextTargetDate = '';

  // Filter: date vs all assigned
  viewMode: 'date' | 'all' = 'all';

  highPriorityCount = 0;
  mediumPriorityCount = 0;
  lowPriorityCount = 0;
  highPriorityTotal = 0;
  mediumPriorityTotal = 0;
  lowPriorityTotal = 0;

  expandedDescIds = new Set<number>();
  readonly DESC_LIMIT = 70;

  pendingDoneId: number | null = null;
  pendingDoneNote = '';

  // Add Next Task modal state
  nextTaskParent: TodoGoal | null = null;
  nextTaskUserId: number | null = null;
  nextTaskInstructions = '';
  nextTaskPriority = 'MEDIUM';
  nextTaskTargetDate = '';

  // Workflow History modal state
  historyWorkflowId: string | null = null;
  historySteps: TodoGoal[] = [];
  historyEntries: TodoGoalHistoryEntry[] = [];

  readonly PRIORITY_ORDER: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };
  readonly PAGE_KEY = Constants.PAGE_KEYS.DAILY_TASKS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly statusOptions = Constants.TENDERS_DEPOSITS.TASK_STATUS_OPTIONS;

  constructor(
    private todoService: TodoService,
    public permissionService: PermissionService
  ) {}

  ngOnInit(): void {
    this.loadAssignableUsers();
    this.loadTodos();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.DAILY_TASKS], () => {
      this.loadTodos();
    }, this.PAGE_KEY);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  get todayString(): string {
    return getTodayIstIso();
  }

  get currentDateString(): string {
    return this.currentDateStr;
  }

  loadAssignableUsers(): void {
    this.todoService.getAssignableUsers().subscribe({
      next: users => { this.assignableUsers = users || []; },
      error: () => { this.assignableUsers = []; }
    });
  }

  loadTodos(): void {
    const filterDate = this.viewMode === 'date' ? this.currentDateStr : undefined;
    this.todoService.getActiveTodos(filterDate).subscribe({
      next: data => {
        this.todos = (data || []).sort((a, b) => {
          const doneA = a.isDone ? 1 : 0;
          const doneB = b.isDone ? 1 : 0;
          if (doneA !== doneB) return doneA - doneB;
          return (this.PRIORITY_ORDER[a.priority] ?? 3) - (this.PRIORITY_ORDER[b.priority] ?? 3);
        });
        this.calculateMetrics();
      },
      error: () => {
        this.toastService.error('Failed to load tasks.');
      }
    });
  }

  setViewMode(mode: 'date' | 'all'): void {
    this.viewMode = mode;
    this.loadTodos();
  }

  calculateMetrics(): void {
    this.highPriorityCount = this.todos.filter(t => t.priority === 'HIGH' && !t.isDone).length;
    this.mediumPriorityCount = this.todos.filter(t => t.priority === 'MEDIUM' && !t.isDone).length;
    this.lowPriorityCount = this.todos.filter(t => t.priority === 'LOW' && !t.isDone).length;
    this.highPriorityTotal = this.todos.filter(t => t.priority === 'HIGH').length;
    this.mediumPriorityTotal = this.todos.filter(t => t.priority === 'MEDIUM').length;
    this.lowPriorityTotal = this.todos.filter(t => t.priority === 'LOW').length;
  }

  onDateChange(dateStr: string): void {
    if (dateStr) {
      this.currentDateStr = dateStr;
      this.viewMode = 'date';
      this.loadTodos();
    }
  }

  shiftDate(days: number): void {
    const [y, m, d] = this.currentDateStr.split('-').map(Number);
    const dt = new Date(Date.UTC(y, m - 1, d + days));
    this.currentDateStr = dt.toISOString().slice(0, 10);
    this.viewMode = 'date';
    this.loadTodos();
  }

  prevDay(): void { this.shiftDate(-1); }
  nextDay(): void { this.shiftDate(1); }
  today(): void {
    this.currentDateStr = getTodayIstIso();
    this.viewMode = 'date';
    this.loadTodos();
  }

  addTodo(): void {
    if (!this.newTodo.taskDescription || !this.newTodo.taskDescription.trim()) {
      this.toastService.warning('Please enter a task description.');
      return;
    }
    const payload: TodoGoal = {
      taskDescription: this.newTodo.taskDescription.trim(),
      priority: this.newTodo.priority,
      targetDate: this.newTodoDate,
      instructions: this.newTodo.instructions || undefined,
      assignedToUserId: this.newTodo.assignedToUserId || undefined
    };
    if (this.enableNextOnCreate && this.createNextUserId && this.createNextInstructions.trim()) {
      payload.nextAssignedToUserId = this.createNextUserId;
      payload.nextInstructions = this.createNextInstructions.trim();
      payload.nextPriority = this.createNextPriority;
      payload.nextTargetDate = this.createNextTargetDate || undefined;
    }
    this.todoService.createTodo(payload).subscribe({
      next: () => {
        this.toastService.success('Task created and assigned successfully!');
        this.newTodo = { taskDescription: '', priority: 'MEDIUM', targetDate: '', assignedToUserId: null, instructions: '' };
        this.newTodoDate = getTodayIstIso();
        this.enableNextOnCreate = false;
        this.createNextUserId = null;
        this.createNextInstructions = '';
        this.createNextPriority = 'MEDIUM';
        this.createNextTargetDate = '';
        this.loadTodos();
      },
      error: err => this.toastService.error(err?.error?.message || 'Failed to create task.')
    });
  }

  onStatusChange(todo: TodoGoal, nextStatus: string): void {
    if (!todo.id) return;
    if (nextStatus === 'Completed') {
      this.startMarkDone(todo);
      return;
    }
    this.todoService.changeStatus(todo.id, nextStatus).subscribe({
      next: () => {
        this.toastService.success(`Task marked as ${nextStatus}.`);
        this.loadTodos();
      },
      error: err => this.toastService.error(err?.error?.message || 'Could not update status.')
    });
  }

  startMarkDone(todo: TodoGoal): void {
    if (todo.isDone) return;
    this.pendingDoneId = todo.id!;
    this.pendingDoneNote = '';
  }

  cancelDone(): void {
    this.pendingDoneId = null;
    this.pendingDoneNote = '';
  }

  confirmDone(todo: TodoGoal): void {
    if (!todo.id) return;
    this.todoService.changeStatus(todo.id, 'Completed', this.pendingDoneNote || undefined).subscribe({
      next: () => {
        this.pendingDoneId = null;
        this.pendingDoneNote = '';
        this.toastService.success('Task completed! Any linked next task has been passed automatically.');
        this.loadTodos();
      },
      error: err => this.toastService.error(err?.error?.message || 'Could not complete task.')
    });
  }

  undoDone(todo: TodoGoal): void {
    if (!todo.id || !todo.isDone) return;
    this.todoService.changeStatus(todo.id, 'Pending').subscribe({
      next: () => this.loadTodos(),
      error: err => this.toastService.error(err?.error?.message || 'Could not reopen task.')
    });
  }

  openNextTaskModal(todo: TodoGoal): void {
    this.nextTaskParent = todo;
    this.nextTaskUserId = null;
    this.nextTaskInstructions = '';
    this.nextTaskPriority = 'MEDIUM';
    this.nextTaskTargetDate = getTodayIstIso();
  }

  closeNextTaskModal(): void {
    this.nextTaskParent = null;
  }

  saveNextTask(): void {
    if (!this.nextTaskParent?.id || !this.nextTaskUserId || !this.nextTaskInstructions.trim()) {
      this.toastService.warning('Please choose the next user and enter instructions.');
      return;
    }
    this.todoService.addNextTask(this.nextTaskParent.id, {
      nextAssignedToUserId: this.nextTaskUserId,
      instructions: this.nextTaskInstructions.trim(),
      priority: this.nextTaskPriority,
      targetDate: this.nextTaskTargetDate || undefined
    }).subscribe({
      next: () => {
        this.toastService.success('Next task queued! It will activate automatically once this task is completed.');
        this.closeNextTaskModal();
        this.loadTodos();
      },
      error: err => this.toastService.error(err?.error?.message || 'Could not add next task.')
    });
  }

  unlockStep(todo: TodoGoal): void {
    if (!todo.id) return;
    this.todoService.unlockStep(todo.id).subscribe({
      next: () => {
        this.toastService.success('Step unlocked and started early.');
        this.loadTodos();
      },
      error: err => this.toastService.error(err?.error?.message || 'Only authorised admins can unlock a step early.')
    });
  }

  openWorkflowHistory(todo: TodoGoal): void {
    if (!todo.workflowId) return;
    this.historyWorkflowId = todo.workflowId;
    this.historySteps = [];
    this.historyEntries = [];
    this.todoService.getWorkflowHistory(todo.workflowId).subscribe({
      next: res => {
        this.historySteps = res.steps || [];
        this.historyEntries = res.history || [];
      },
      error: () => this.toastService.error('Could not load workflow history.')
    });
  }

  closeWorkflowHistory(): void {
    this.historyWorkflowId = null;
  }

  formatIst(ts: string): string {
    return `${formatIstDateTime(ts)} IST`;
  }

  moveNextDay(todo: TodoGoal, event: Event): void {
    event.stopPropagation();
    if (!todo.id || todo.isDone) return;
    const base = todo.targetDate || getTodayIstIso();
    const [y, m, d] = base.split('-').map(Number);
    const nextIso = new Date(Date.UTC(y, m - 1, d + 1)).toISOString().slice(0, 10);
    this.todoService.updateTodo(todo.id, { targetDate: nextIso }).subscribe(() => {
      this.loadTodos();
    });
  }

  toggleDesc(todo: TodoGoal): void {
    if (!todo.id) return;
    if (this.expandedDescIds.has(todo.id)) {
      this.expandedDescIds.delete(todo.id);
    } else {
      this.expandedDescIds.add(todo.id);
    }
  }

  isDescExpanded(todo: TodoGoal): boolean {
    return !!todo.id && this.expandedDescIds.has(todo.id);
  }

  shortDesc(text: string): string {
    return text.length > this.DESC_LIMIT ? text.slice(0, this.DESC_LIMIT).trimEnd() + '…' : text;
  }

  deleteTodo(todo: TodoGoal, event: Event): void {
    event.stopPropagation();
    if (todo.id) {
      this.todoService.deleteTodo(todo.id).subscribe(() => this.loadTodos());
    }
  }
}
