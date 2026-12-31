import { Component, Input, OnInit, OnDestroy, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { RabFdrRecord, RabFdrService, RabFdrSummary } from '../../../services/rab-fdr.service';
import { Project, ProjectService } from '../../../services/project.service';
import { PermissionService } from '../../../services/permission.service';
import { ToastService } from '../../../services/toast.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { RealtimeService } from '../../../services/realtime.service';
import { Constants } from '../../../utils/constant';
import { getTodayIstIso } from '../../../utils/date-time.util';

@Component({
  selector: 'app-rab-fdr-panel',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './rab-fdr-panel.component.html',
  styleUrl: './rab-fdr-panel.component.css'
})
export class RabFdrPanelComponent implements OnInit, OnDestroy {
  private readonly rabFdrService = inject(RabFdrService);
  private readonly projectService = inject(ProjectService);
  private readonly permissionService = inject(PermissionService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;

  @Input() compact = false;
  @Input() showAddButton = true;
  @Input() projectIdFilter: number | null = null;

  readonly statusOptions = Constants.TENDERS_DEPOSITS.RAB_FDR_STATUS_OPTIONS;
  readonly pageSizes = Constants.PAGINATION.OPTIONS;
  readonly ICONS = Constants.ICONS;

  rows: RabFdrRecord[] = [];
  projects: Project[] = [];
  summary: RabFdrSummary = {
    totalCount: 0,
    submittedAmount: 0, submittedCount: 0,
    pendingReleaseAmount: 0, pendingReleaseCount: 0,
    releasedAmount: 0, releasedCount: 0,
    upcomingAmount: 0, upcomingCount: 0,
    overdueAmount: 0, overdueCount: 0
  };
  searchQuery = '';
  statusFilter = 'ALL';
  page = 0;
  pageSize = 10;

  showModal = false;
  editingId: number | null = null;
  form: Partial<RabFdrRecord> = {};

  get canEdit(): boolean {
    return this.permissionService.can(Constants.PAGE_KEYS.RA_BILLS, Constants.ACTION_KEYS.CREATE)
      || this.permissionService.can(Constants.PAGE_KEYS.RA_BILLS, Constants.ACTION_KEYS.EDIT)
      || this.permissionService.can(Constants.PAGE_KEYS.DEPOSITS, Constants.ACTION_KEYS.EDIT);
  }

  get hasActiveFilters(): boolean {
    return !!this.searchQuery.trim() || this.statusFilter !== 'ALL';
  }

  get filteredRows(): RabFdrRecord[] {
    const q = this.searchQuery.trim().toLowerCase();
    return this.rows.filter(r => {
      if (this.statusFilter === 'UPCOMING' && r.alertStatus !== 'UPCOMING') return false;
      if (this.statusFilter === 'OVERDUE' && r.alertStatus !== 'OVERDUE') return false;
      if (['Pending', 'Submitted', 'Released'].includes(this.statusFilter) && r.status !== this.statusFilter) return false;
      if (!q) return true;
      return (r.projectName || '').toLowerCase().includes(q)
        || (r.tenderId || '').toLowerCase().includes(q)
        || (r.raBillNo || '').toLowerCase().includes(q)
        || (r.fdrNo || '').toLowerCase().includes(q)
        || (r.bankName || '').toLowerCase().includes(q)
        || (r.departmentName || '').toLowerCase().includes(q);
    });
  }

  get totalFiltered(): number {
    return this.filteredRows.length;
  }

  get totalPages(): number {
    return Math.max(1, Math.ceil(this.totalFiltered / this.pageSize));
  }

  get pagedRows(): RabFdrRecord[] {
    const safePage = Math.min(this.page, this.totalPages - 1);
    const start = safePage * this.pageSize;
    return this.filteredRows.slice(start, start + this.pageSize);
  }

  get showingFrom(): number {
    return this.totalFiltered === 0 ? 0 : Math.min(this.page, this.totalPages - 1) * this.pageSize + 1;
  }

  get showingTo(): number {
    return Math.min((Math.min(this.page, this.totalPages - 1) + 1) * this.pageSize, this.totalFiltered);
  }

  get visiblePages(): number[] {
    const totalP = this.totalPages;
    const maxButtons = 5;
    let start = Math.max(0, this.page - Math.floor(maxButtons / 2));
    const end = Math.min(totalP - 1, start + maxButtons - 1);
    start = Math.max(0, end - maxButtons + 1);
    const pages: number[] = [];
    for (let i = start; i <= end; i++) {
      pages.push(i);
    }
    return pages;
  }

  onFilterChange(): void {
    this.page = 0;
  }

  onPageSizeChange(): void {
    this.page = 0;
  }

  clearFilters(): void {
    this.searchQuery = '';
    this.statusFilter = 'ALL';
    this.page = 0;
  }

  toggleKpiFilter(target: string): void {
    if (this.compact) return;
    this.statusFilter = this.statusFilter === target ? 'ALL' : target;
    this.page = 0;
  }

  goToPage(target: number): void {
    const maxPage = this.totalPages - 1;
    if (target < 0 || target > maxPage || target === this.page) return;
    this.page = target;
  }

  changePage(delta: number): void {
    this.goToPage(this.page + delta);
  }

  get autoFdrAmount(): number {
    const billAmt = Number(this.form.raBillAmount || 0);
    const pct = Number(this.form.fdrPercent || 0);
    return Math.round((billAmt * pct / 100) * 100) / 100;
  }

  ngOnInit(): void {
    this.loadData();
    if (this.showAddButton) {
      this.projectService.getAllProjects(500, 0).subscribe({
        next: (res: any) => {
          const list = Array.isArray(res) ? res : (res?.content || res?.data || []);
          this.projects = list;
        },
        error: () => { this.projects = []; }
      });
    }
    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.RA_BILLS, T.DEPOSITS], () => {
      this.loadData();
    }, Constants.PAGE_KEYS.RA_BILLS);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  loadData(): void {
    this.rabFdrService.getAll(this.projectIdFilter).subscribe({
      next: res => {
        this.rows = res.data || [];
        if (this.page >= this.totalPages) {
          this.page = Math.max(0, this.totalPages - 1);
        }
        if (res.summary) {
          this.summary = res.summary;
        }
      },
      error: () => { /* leave existing state */ }
    });
  }

  openCreateModal(): void {
    this.editingId = null;
    this.form = {
      projectId: this.projectIdFilter || undefined,
      raBillNo: '',
      raBillDate: getTodayIstIso(),
      raBillAmount: 0,
      fdrPercent: 5,
      fdrNo: '',
      bankName: '',
      submissionDate: getTodayIstIso(),
      maturityDate: null,
      releaseDueDate: null,
      manualDueDateOverride: false,
      status: 'Pending',
      actualReleaseDate: null,
      remarks: ''
    };
    this.showModal = true;
  }

  openEditModal(row: RabFdrRecord): void {
    this.editingId = row.id || null;
    this.form = { ...row };
    this.showModal = true;
  }

  closeModal(): void {
    this.showModal = false;
  }

  save(): void {
    if (!this.form.projectId) {
      this.toastService.warning('Please select a project.');
      return;
    }
    if (!this.form.raBillNo?.trim()) {
      this.toastService.warning('RA Bill No. is required.');
      return;
    }
    if (Number(this.form.raBillAmount || 0) <= 0) {
      this.toastService.warning('RA Bill Amount must be greater than 0.');
      return;
    }
    if (this.form.status === 'Released' && !this.form.actualReleaseDate) {
      this.toastService.error('Actual Release Date is required when status is Released.');
      return;
    }
    const req$ = this.editingId
      ? this.rabFdrService.update(this.editingId, this.form)
      : this.rabFdrService.create(this.form);
    req$.subscribe({
      next: () => {
        this.toastService.success(this.editingId ? 'RAB FDR updated!' : 'RAB FDR saved!');
        this.closeModal();
        this.loadData();
      },
      error: err => this.toastService.error(err?.error?.message || 'Failed to save RAB FDR.')
    });
  }

  async deleteRow(row: RabFdrRecord): Promise<void> {
    if (!row.id) return;
    const ok = await this.confirmDialog.confirm({
      title: 'Delete RAB FDR',
      message: `Delete RAB FDR entry for ${row.raBillNo}?`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!ok) return;
    this.rabFdrService.delete(row.id).subscribe({
      next: () => {
        this.toastService.success('RAB FDR deleted.');
        this.loadData();
      },
      error: () => this.toastService.error('Failed to delete RAB FDR.')
    });
  }
}
