import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { DepositRow, DepositService } from '../../services/deposit.service';
import { PermissionService } from '../../services/permission.service';
import { ToastService } from '../../services/toast.service';
import { IndianNumberDirective } from '../../directives/indian-number.directive';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-deposits',
  standalone: true,
  imports: [CommonModule, FormsModule, IndianNumberDirective],
  templateUrl: './deposits.component.html',
  styleUrl: './deposits.component.css'
})
export class DepositsComponent implements OnInit {
  private readonly depositService = inject(DepositService);
  private readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);

  readonly PAGE_KEY = Constants.PAGE_KEYS.DEPOSITS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly depositTypes = Constants.TENDERS_DEPOSITS.DEPOSIT_TYPE_OPTIONS;
  readonly statusOptions = Constants.TENDERS_DEPOSITS.DEPOSIT_STATUS_OPTIONS;
  readonly alertLabels = Constants.TENDERS_DEPOSITS.ALERT_LABELS;

  rows: DepositRow[] = [];
  alerts: DepositRow[] = [];
  totalReceived = 0;
  totalPending = 0;
  totalNotReceived = 0;

  projectFilter = '';
  typeFilter = 'ALL';
  statusFilter = 'ALL';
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
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  loadDeposits(): void {
    this.isLoading = true;
    this.depositService.getAll({
      projectId: this.projectFilter || undefined,
      depositType: this.typeFilter,
      status: this.statusFilter
    }).subscribe({
      next: res => {
        this.rows = res.data || [];
        this.alerts = res.alerts || [];
        this.totalReceived = Number(res.totalReceived || 0);
        this.totalPending = Number(res.totalPending || 0);
        this.totalNotReceived = Number(res.totalNotReceived || 0);

        if (!this.projectFilter && this.typeFilter === 'ALL' && this.statusFilter === 'ALL') {
          const map = new Map<number, string>();
          for (const r of this.rows) {
            map.set(r.projectId, r.projectName);
          }
          this.uniqueProjects = Array.from(map.entries()).map(([id, name]) => ({ id, name }));
        }
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
      }
    });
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
