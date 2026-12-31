import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { DepositRow, DepositService } from '../../services/deposit.service';
import { PermissionService } from '../../services/permission.service';
import { ToastService } from '../../services/toast.service';
import { IndianNumberDirective } from '../../directives/indian-number.directive';
import { RabFdrPanelComponent } from '../shared/rab-fdr-panel/rab-fdr-panel.component';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-deposits',
  standalone: true,
  imports: [CommonModule, FormsModule, IndianNumberDirective, RabFdrPanelComponent],
  templateUrl: './deposits.component.html',
  styleUrl: './deposits.component.css'
})
export class DepositsComponent implements OnInit, OnDestroy {
  private readonly depositService = inject(DepositService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);

  readonly PAGE_KEY = Constants.PAGE_KEYS.DEPOSITS;
  readonly ICONS = Constants.ICONS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly depositTypes = Constants.TENDERS_DEPOSITS.DEPOSIT_TYPE_OPTIONS;
  readonly statusOptions = Constants.TENDERS_DEPOSITS.DEPOSIT_STATUS_OPTIONS;
  readonly sortOptions = Constants.TENDERS_DEPOSITS.DEPOSIT_SORT_OPTIONS;
  readonly alertLabels = Constants.TENDERS_DEPOSITS.ALERT_LABELS;

  allRows: DepositRow[] = [];
  alerts: DepositRow[] = [];

  projectFilter = '';
  typeFilter = 'ALL';
  statusFilter = 'ALL';
  searchQuery = '';
  sortBy = 'DEFAULT';
  isLoading = false;

  uniqueProjects: Array<{ id: number; name: string }> = [];

  editingRow: DepositRow | null = null;
  editStatus = 'Pending';
  editReleaseDate = '';
  editAmount = 0;
  editRemarks = '';
  isSaving = false;

  ngOnInit(): void {
    this.loadDeposits();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.DEPOSITS, T.PROJECTS, T.NEW_TENDERS, T.RA_BILLS],
      () => {
        this.loadDeposits();
      },
      this.PAGE_KEY
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  get hasActiveFilters(): boolean {
    return !!this.searchQuery.trim()
      || !!this.projectFilter
      || this.typeFilter !== 'ALL'
      || this.statusFilter !== 'ALL'
      || this.sortBy !== 'DEFAULT';
  }

  get rows(): DepositRow[] {
    const q = this.searchQuery.trim().toLowerCase();
    const numericQuery = q.replace(/,/g, '').replace(/₹/g, '').trim();

    const filtered = this.allRows.filter(row => {
      if (this.projectFilter && String(row.projectId) !== String(this.projectFilter)) {
        return false;
      }
      if (this.typeFilter !== 'ALL' && row.depositType !== this.typeFilter) {
        return false;
      }
      if (this.statusFilter !== 'ALL' && row.status !== this.statusFilter) {
        return false;
      }
      if (!q) {
        return true;
      }
      const label = this.getTypeLabel(row.depositType).toLowerCase();
      const rawAmt = String(row.amount ?? '');
      const formattedAmt = Number(row.amount || 0).toLocaleString(Constants.APP.LOCALE);
      return (row.projectName || '').toLowerCase().includes(q)
        || (row.tenderId || '').toLowerCase().includes(q)
        || (row.depositType || '').toLowerCase().includes(q)
        || label.includes(q)
        || rawAmt.includes(numericQuery)
        || formattedAmt.includes(q);
    });

    if (this.sortBy === 'DEFAULT') {
      return filtered;
    }

    return [...filtered].sort((a, b) => this.compareBySelectedSort(a, b));
  }

  private compareBySelectedSort(a: DepositRow, b: DepositRow): number {
    const isRelease = this.sortBy.startsWith('RELEASE_DATE');
    const isAsc = this.sortBy.endsWith('_ASC');
    const dateA = isRelease ? a.releaseDate : a.liabilityEndDate;
    const dateB = isRelease ? b.releaseDate : b.liabilityEndDate;

    const hasA = !!dateA;
    const hasB = !!dateB;
    if (!hasA && !hasB) return 0;
    if (!hasA) return 1; // Always push rows without a date to the end
    if (!hasB) return -1;

    const timeA = new Date(dateA!).getTime();
    const timeB = new Date(dateB!).getTime();
    return isAsc ? timeA - timeB : timeB - timeA;
  }

  get totalReceived(): number {
    return this.rows
      .filter(r => r.status === 'Received')
      .reduce((sum, r) => sum + (Number(r.amount) || 0), 0);
  }

  get totalPending(): number {
    return this.rows
      .filter(r => r.status !== 'Received' && r.status !== 'Not Received')
      .reduce((sum, r) => sum + (Number(r.amount) || 0), 0);
  }

  get totalNotReceived(): number {
    return this.rows
      .filter(r => r.status === 'Not Received')
      .reduce((sum, r) => sum + (Number(r.amount) || 0), 0);
  }

  loadDeposits(): void {
    this.isLoading = true;
    this.depositService.getAll({}).subscribe({
      next: res => {
        this.allRows = res.data || [];
        this.alerts = res.alerts || [];
        const map = new Map<number, string>();
        for (const r of this.allRows) {
          map.set(r.projectId, r.projectName);
        }
        this.uniqueProjects = Array.from(map.entries()).map(([id, name]) => ({ id, name }));
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
      }
    });
  }

  toggleColumnSort(column: 'RELEASE_DATE' | 'LIABILITY_END'): void {
    const asc = `${column}_ASC`;
    const desc = `${column}_DESC`;
    this.sortBy = this.sortBy === asc ? desc : asc;
  }

  clearAllFilters(): void {
    this.searchQuery = '';
    this.projectFilter = '';
    this.typeFilter = 'ALL';
    this.statusFilter = 'ALL';
    this.sortBy = 'DEFAULT';
  }

  openEditModal(row: DepositRow): void {
    this.editingRow = row;
    this.editStatus = row.status || 'Pending';
    this.editReleaseDate = row.releaseDate ? row.releaseDate.slice(0, 10) : '';
    this.editAmount = Number(row.amount || 0);
    this.editRemarks = row.remarks || '';
  }

  closeEditModal(): void {
    this.editingRow = null;
  }

  saveDeposit(): void {
    if (!this.editingRow) return;
    if (this.editStatus === 'Received' && !this.editReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.DEPOSIT_RELEASE_DATE_REQUIRED_MSG);
      return;
    }
    this.isSaving = true;
    this.depositService.updateDeposit(this.editingRow.projectId, {
      depositType: this.editingRow.depositType,
      status: this.editStatus,
      releaseDate: this.editStatus === 'Received' ? this.editReleaseDate : null,
      amount: (this.editingRow.depositType === 'ADDITIONAL_SD' || this.editingRow.depositType === 'RM_FIRST' || this.editingRow.depositType === 'RM_LAST')
        ? this.editAmount
        : null,
      remarks: this.editRemarks || null
    }).subscribe({
      next: () => {
        this.isSaving = false;
        this.editingRow = null;
        this.loadDeposits();
      },
      error: () => {
        this.isSaving = false;
      }
    });
  }

  getTypeLabel(type: string): string {
    const found = this.depositTypes.find(t => t.value === type);
    return found ? found.label : type;
  }

  getStatusClass(status: string): string {
    if (status === 'Received') return 'dp-badge received';
    if (status === 'Not Received') return 'dp-badge not-received';
    return 'dp-badge pending';
  }

  getAlertClass(level?: string): string {
    if (level === 'OVERDUE') return 'dp-alert overdue';
    if (level === 'DUE') return 'dp-alert due';
    return 'dp-alert upcoming';
  }

  getAlertLabel(level?: string): string {
    if (!level) return '';
    return this.alertLabels[level] || level;
  }
}
