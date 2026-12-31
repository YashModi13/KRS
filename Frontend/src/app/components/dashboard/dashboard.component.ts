import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';

import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { TodoService, TodoGoal } from '../../services/todo.service';
import { ProjectService, SubSiteTimeLimitAlert } from '../../services/project.service';
import { DepositRow, DepositService } from '../../services/deposit.service';
import { NewTenderService, SubmissionReminder } from '../../services/new-tender.service';
import { PermissionService } from '../../services/permission.service';
import { Constants } from '../../utils/constant';
import { RabFdrPanelComponent } from '../shared/rab-fdr-panel/rab-fdr-panel.component';
import { Router, RouterLink } from '@angular/router';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink, RabFdrPanelComponent],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.css'
})
export class DashboardComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  readonly PAGE_DAILY_TASKS = Constants.PAGE_KEYS.DAILY_TASKS;
  readonly PAGE_DEPOSITS = Constants.PAGE_KEYS.DEPOSITS;
  readonly ICONS = Constants.ICONS;
  readonly alertLabels = Constants.TENDERS_DEPOSITS.ALERT_LABELS;
  readonly submissionFilterOptions = Constants.TENDERS_DEPOSITS.SUBMISSION_FILTER_OPTIONS;
  liabilityAlerts: DepositRow[] = [];
  submissionReminders: SubmissionReminder[] = [];
  allNotSubmittedTenders: SubmissionReminder[] = [];
  submissionFilter = 'ALL';
  subSiteTimeLimitAlerts: Array<SubSiteTimeLimitAlert & { daysText: string; daysColor: string }> = [];
  todos: TodoGoal[] = [];
  newTodo: TodoGoal = { taskDescription: '', priority: 'MEDIUM', targetDate: '' };
  /** Date chosen in the Add form — defaults to today, no past dates allowed */
  newTodoDate: string = this.localDateStr(new Date());
  
  // SitePro V3 Dynamic Dashboard Summary Metrics
  totalProjectsCount = 0;
  totalContractValueAmount = 0;
  totalRetentionMoneyAmount = 0;
  totalSecurityDepositAmount = 0;
  dashboardProjects: any[] = [];
  isLoadingProjects = false;

  get formattedContractValue(): string {
    return '₹' + new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 }).format(this.totalContractValueAmount);
  }

  get formattedRetentionMoney(): string {
    return '₹' + new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 }).format(this.totalRetentionMoneyAmount);
  }

  get formattedSecurityDeposit(): string {
    return '₹' + new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 }).format(this.totalSecurityDepositAmount);
  }

  highPriorityCount = 0;
  mediumPriorityCount = 0;
  lowPriorityCount = 0;

  highPriorityTotal = 0;
  mediumPriorityTotal = 0;
  lowPriorityTotal = 0;
  
  currentDate: Date = new Date();
  
  /** ID of completed task whose note panel is open */
  expandedTodoId: number | null = null;

  /** IDs of tasks whose full description is expanded */
  expandedDescIds = new Set<number>();

  readonly DESC_LIMIT = 70; // chars shown when collapsed

  toggleDesc(todo: TodoGoal) {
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

  /** ID of pending task currently in "confirm done" mode */
  pendingDoneId: number | null = null;
  /** Temp note typed before confirming done */
  pendingDoneNote: string = '';

  maxTimeLimitDays = 90;

  constructor(
    private todoService: TodoService,
    private projectService: ProjectService,
    private depositService: DepositService,
    private newTenderService: NewTenderService,
    private router: Router,
    public permissionService: PermissionService
  ) {}

  ngOnInit() {
    this.loadDashboardConfig();
    this.loadTodos();
    this.loadProjectMetrics();
    this.loadLiabilityAlerts();
    this.loadSubSiteTimeLimits();
    this.loadSubmissionReminders();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.DASHBOARD, T.PROJECTS, T.NEW_TENDERS, T.DEPOSITS, T.RA_BILLS, T.APPROVALS, T.DAILY_TASKS],
      () => {
        this.loadTodos();
        this.loadProjectMetrics();
        this.loadLiabilityAlerts();
        this.loadSubSiteTimeLimits();
        this.loadSubmissionReminders();
      },
      Constants.PAGE_KEYS.DASHBOARD
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  loadSubmissionReminders() {
    this.newTenderService.getSubmissionReminders(true).subscribe({
      next: rows => {
        const all = rows || [];
        this.allNotSubmittedTenders = all;
        // Keep active urgent reminders (overdue, last day today, <= 7 days) for the Alerts card
        this.submissionReminders = all.filter(r => r.overdue || r.lastDayToday || r.dueIn7Days);
      },
      error: () => {
        this.allNotSubmittedTenders = [];
        this.submissionReminders = [];
      }
    });
  }

  get lastDayTodayTenders(): SubmissionReminder[] {
    return this.allNotSubmittedTenders.filter(r => r.lastDayToday || r.level === 'LAST_DAY_TODAY');
  }

  get filteredDashboardSubmissions(): SubmissionReminder[] {
    if (this.submissionFilter === 'ALL' || this.submissionFilter === 'NOT_SUBMITTED') {
      return this.allNotSubmittedTenders;
    }
    if (this.submissionFilter === 'DUE_7D') {
      return this.allNotSubmittedTenders.filter(r => !r.overdue && r.dueIn7Days);
    }
    if (this.submissionFilter === 'LAST_DAY_TODAY') {
      return this.allNotSubmittedTenders.filter(r => r.lastDayToday || r.level === 'LAST_DAY_TODAY');
    }
    if (this.submissionFilter === 'OVERDUE') {
      return this.allNotSubmittedTenders.filter(r => r.overdue || r.level === 'OVERDUE');
    }
    return this.allNotSubmittedTenders;
  }

  openTenderInNewTenderTab(tenderId: number): void {
    this.router.navigate(['/new-tenders'], { queryParams: { editId: tenderId } });
  }

  loadSubSiteTimeLimits() {
    this.projectService.getSubSiteTimeLimits().subscribe({
      next: (rows) => {
        this.subSiteTimeLimitAlerts = (rows || []).map(r => {
          let daysColor = '#22c55e';
          let daysText = `${r.daysLeft} days left`;
          if (r.expired || r.daysLeft < 0) {
            daysColor = '#ef4444';
            daysText = `Time Limit Expired (${r.daysOver || Math.abs(r.daysLeft)}d over)`;
          } else if (r.daysLeft <= 15) {
            daysColor = '#f97316';
          } else if (r.daysLeft <= 45) {
            daysColor = '#f59e0b';
          }
          return { ...r, daysText, daysColor };
        });
      },
      error: () => {
        this.subSiteTimeLimitAlerts = [];
      }
    });
  }

  getDepositTypeShortLabel(type: string): string {
    if (type === 'RM_FIRST') return 'RM (First)';
    if (type === 'RM_LAST') return 'RM (Last)';
    if (type === 'SD') return 'SD';
    return type;
  }

  isCompletedStatus(status?: string): boolean {
    const s = (status || '').trim().toLowerCase();
    return s === 'completed' || s === 'work completed';
  }

  loadLiabilityAlerts() {
    this.depositService.getLiabilityAlerts().subscribe({
      next: rows => {
        this.liabilityAlerts = rows || [];
      },
      error: () => {
        this.liabilityAlerts = [];
      }
    });
  }

  getAlertLabel(level?: string): string {
    if (!level) return '';
    return this.alertLabels[level] || level;
  }

  loadDashboardConfig() {
    this.projectService.getDashboardConfig().subscribe({
      next: (config) => {
        if (config && config.maxTimeLimitDays) {
          this.maxTimeLimitDays = config.maxTimeLimitDays;
        }
      },
      error: () => {}
    });
  }

  loadProjectMetrics() {
    this.isLoadingProjects = true;
    this.projectService.getAllProjects(100, 0).subscribe({
      next: (res) => {
        this.isLoadingProjects = false;
        if (res && res.data) {
          this.dashboardProjects = res.data;
          this.totalProjectsCount = res.total || res.data.length;
          
          let totalContract = 0;
          let totalSD = 0;
          let totalRM = 0;

          res.data.forEach(p => {
            totalContract += (p.finalContractAmount || p.tenderedCost || p.estimatedTenderCost || 0);
            totalSD += (p.securityDepositAmount || 0);
            
            // Calculate Retention Money from RA bills if available, or retentionMoneyPerBill
            if (p.raBills && p.raBills.length > 0) {
              p.raBills.forEach(b => {
                totalRM += (b.rm5Percent || 0);
              });
            } else if (p.retentionMoneyPerBill) {
              totalRM += p.retentionMoneyPerBill;
            }
          });

          this.totalContractValueAmount = totalContract;
          this.totalSecurityDepositAmount = totalSD;
          this.totalRetentionMoneyAmount = totalRM;
        } else {
          this.resetMetrics();
        }
      },
      error: () => {
        this.isLoadingProjects = false;
        this.resetMetrics();
      }
    });
  }

  resetMetrics() {
    this.totalProjectsCount = 0;
    this.totalContractValueAmount = 0;
    this.totalSecurityDepositAmount = 0;
    this.totalRetentionMoneyAmount = 0;
    this.dashboardProjects = [];
  }

  get timeLimitProjects(): any[] {
    if (!this.dashboardProjects || this.dashboardProjects.length === 0) return [];
    
    const today = new Date();
    const list = this.dashboardProjects.map((p) => {
      let targetEndDate: Date | null = null;
      
      if (p.completionDateExtended) {
        targetEndDate = new Date(p.completionDateExtended);
      } else if (p.timeLimitExtension) {
        targetEndDate = new Date(p.timeLimitExtension);
      } else if (p.completionDateActual) {
        targetEndDate = new Date(p.completionDateActual);
      } else if (p.workOrderDate) {
        const woDate = new Date(p.workOrderDate);
        let durationDays = 180;
        if (p.timeLimit) {
          const matchDays = p.timeLimit.match(/(\d+)\s*day/i);
          const matchMonths = p.timeLimit.match(/(\d+)\s*month/i);
          if (matchDays) durationDays = parseInt(matchDays[1], 10);
          else if (matchMonths) durationDays = parseInt(matchMonths[1], 10) * 30;
        }
        targetEndDate = new Date(woDate.getTime() + durationDays * 24 * 60 * 60 * 1000);
      } else if (p.dateOfSub) {
        const subDate = new Date(p.dateOfSub);
        targetEndDate = new Date(subDate.getTime() + 180 * 24 * 60 * 60 * 1000);
      }

      if (!targetEndDate || isNaN(targetEndDate.getTime())) {
        return null;
      }

      const diffTime = targetEndDate.getTime() - today.getTime();
      const daysLeft = Math.ceil(diffTime / (1000 * 60 * 60 * 24));
      
      let progressPct = 0;
      if (p.workOrderDate) {
        const woDate = new Date(p.workOrderDate);
        const totalDuration = targetEndDate.getTime() - woDate.getTime();
        const elapsed = today.getTime() - woDate.getTime();
        if (totalDuration > 0) {
          progressPct = Math.min(100, Math.max(0, Math.round((elapsed / totalDuration) * 100)));
        } else {
          progressPct = daysLeft < 0 ? 100 : 50;
        }
      } else {
        progressPct = daysLeft < 0 ? 100 : Math.max(10, Math.min(90, Math.round(100 - (daysLeft * 0.5))));
      }

      let daysColor = '#22c55e';
      let daysText = `${daysLeft}d`;
      if (daysLeft < 0) {
        daysColor = '#ef4444';
        daysText = `${Math.abs(daysLeft)}d over`;
      } else if (daysLeft <= 15) {
        daysColor = '#f97316';
      } else if (daysLeft <= 45) {
        daysColor = '#f59e0b';
      }

      return {
        ...p,
        daysLeft,
        daysText,
        daysColor,
        progressPct
      };
    }).filter((p): p is any => p !== null && p.daysLeft <= this.maxTimeLimitDays);

    return list.sort((a, b) => a.daysLeft - b.daysLeft);
  }

  getProjectDisplayLabel(p: any): string {
    const pkg = p?.packageNo || p?.noticeNo || p?.nameOfWork || p?.departmentName || (p?.workOrderNumber ? `WO: ${p.workOrderNumber}` : `Project #${p?.id || ''}`);
    const tenderId = p?.tenderId ? String(p.tenderId).trim() : '';
    return tenderId ? `${pkg} · Tender ID: ${tenderId}` : pkg;
  }

  get siteproAlerts(): any[] {
    if (!this.subSiteTimeLimitAlerts || this.subSiteTimeLimitAlerts.length === 0) return [];
    const alerts: any[] = [];
    this.subSiteTimeLimitAlerts.forEach(item => {
      const label = `${item.projectName}${item.tenderId ? ' · Tender ID: ' + item.tenderId : ''} — ${item.subSiteName}`;
      if (item.expired || item.daysLeft < 0) {
        alerts.push({
          msg: `Time Limit Expired (${item.daysOver || Math.abs(item.daysLeft)}d over)`,
          project: label,
          pid: item.projectId
        });
      } else if (item.daysLeft <= 60) {
        alerts.push({
          msg: `${item.daysLeft}d left${item.extended ? ' (Extended)' : ''}`,
          project: label,
          pid: item.projectId
        });
      }
    });
    return alerts;
  }

  /** Format a Date to YYYY-MM-DD using LOCAL timezone (not UTC) */
  localDateStr(date: Date): string {
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, '0');
    const d = String(date.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
  }

  formatDate(date: Date): string {
    return this.localDateStr(date);
  }

  get completedTodos(): TodoGoal[] {
    return this.todos.filter(t => t.isDone);
  }

  get pendingTodos(): TodoGoal[] {
    return this.todos.filter(t => !t.isDone && t.isUnlocked !== false);
  }

  get completedTodosCount(): number {
    return this.completedTodos.length;
  }

  get totalTodosCount(): number {
    return this.todos.length;
  }

  readonly PRIORITY_ORDER: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };

  loadTodos() {
    const formattedDate = this.formatDate(this.currentDate);
    this.todoService.getActiveTodos(formattedDate).subscribe(data => {
      this.todos = data.sort((a, b) => {
        // Primary: not-done (0) before done (1)
        const doneA = a.isDone ? 1 : 0;
        const doneB = b.isDone ? 1 : 0;
        if (doneA !== doneB) return doneA - doneB;
        // Secondary: priority within each group
        return (this.PRIORITY_ORDER[a.priority] ?? 3) - (this.PRIORITY_ORDER[b.priority] ?? 3);
      });
      this.calculateMetrics();
    });
  }
  
  prevDay() {
    this.currentDate.setDate(this.currentDate.getDate() - 1);
    this.currentDate = new Date(this.currentDate);
    this.loadTodos();
  }
  
  nextDay() {
    this.currentDate.setDate(this.currentDate.getDate() + 1);
    this.currentDate = new Date(this.currentDate);
    this.loadTodos();
  }
  
  today() {
    this.currentDate = new Date();
    this.loadTodos();
  }

  calculateMetrics() {
    this.highPriorityCount   = this.todos.filter(t => t.priority === 'HIGH'   && !t.isDone).length;
    this.mediumPriorityCount = this.todos.filter(t => t.priority === 'MEDIUM' && !t.isDone).length;
    this.lowPriorityCount    = this.todos.filter(t => t.priority === 'LOW'    && !t.isDone).length;
    this.highPriorityTotal   = this.todos.filter(t => t.priority === 'HIGH').length;
    this.mediumPriorityTotal = this.todos.filter(t => t.priority === 'MEDIUM').length;
    this.lowPriorityTotal    = this.todos.filter(t => t.priority === 'LOW').length;
  }

  /** Today's date string in local timezone — used as min constraint on date inputs */
  get todayString(): string {
    return this.localDateStr(new Date());
  }

  get currentDateString(): string {
    return this.formatDate(this.currentDate);
  }

  onDateChange(dateStr: string) {
    if (dateStr) {
      this.currentDate = new Date(dateStr);
      this.loadTodos();
    }
  }

  addTodo() {
    if (!this.newTodo.taskDescription) return;
    // Use the date chosen in the form (defaults to today)
    this.newTodo.targetDate = this.newTodoDate;
    this.todoService.createTodo(this.newTodo).subscribe(() => {
      this.loadTodos();
      this.newTodo = { taskDescription: '', priority: 'MEDIUM', targetDate: '' };
      // Reset date back to today after adding
      this.newTodoDate = this.todayString;
    });
  }

  // ── Done flow ────────────────────────────────────────────────
  /** Open the "confirm done + note" panel for a pending task */
  startMarkDone(todo: TodoGoal) {
    if (todo.isDone) return;
    this.pendingDoneId  = todo.id!;
    this.pendingDoneNote = '';
  }

  /** Cancel the pending-done panel */
  cancelDone() {
    this.pendingDoneId   = null;
    this.pendingDoneNote = '';
  }

  /** Confirm marking done — note is optional */
  confirmDone(todo: TodoGoal) {
    if (!todo.id) return;
    this.todoService.toggleDone(todo.id, this.pendingDoneNote || undefined).subscribe(() => {
      this.pendingDoneId   = null;
      this.pendingDoneNote = '';
      this.loadTodos();
    });
  }

  /** Quick-undo (un-mark done) via checkbox on a completed task */
  undoDone(todo: TodoGoal) {
    if (!todo.id || !todo.isDone) return;
    this.todoService.toggleDone(todo.id).subscribe(() => {
      this.expandedTodoId = null;
      this.loadTodos();
    });
  }

  /** Save an updated note on an already-completed task */
  saveDoneNote(todo: TodoGoal) {
    if (!todo.id || !todo.isDone) return;
    this.todoService.toggleDone(todo.id, todo.doneNote).subscribe(() => {
      this.loadTodos();
    });
  }
  // ─────────────────────────────────────────────────────────────

  moveNextDay(todo: TodoGoal, event: Event) {
    event.stopPropagation();
    if (!todo.id || todo.isDone) return;
    
    const nextDate = new Date(this.currentDate);
    nextDate.setDate(nextDate.getDate() + 1);
    
    this.todoService.updateTodo(todo.id, { targetDate: this.formatDate(nextDate) }).subscribe(() => {
      this.loadTodos();
    });
  }

  toggleDetails(todo: TodoGoal) {
    if (!todo.isDone) return;
    this.expandedTodoId = this.expandedTodoId === todo.id ? null : todo.id!;
  }

  deleteTodo(todo: TodoGoal, event: Event) {
    event.stopPropagation();
    if (todo.id) {
      this.todoService.deleteTodo(todo.id).subscribe(() => {
        this.loadTodos();
      });
    }
  }
}
