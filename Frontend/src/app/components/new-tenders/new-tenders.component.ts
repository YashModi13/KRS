import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import {
  NewTender,
  NewTenderService,
  NewTenderSummary,
  SubmissionReminder,
  TenderImportPreviewResponse
} from '../../services/new-tender.service';
import { MasterDataService, DepartmentMaster, RefPersonMaster, RelatedToMaster } from '../../services/master-data.service';
import { PermissionService } from '../../services/permission.service';
import { ToastService } from '../../services/toast.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { IndianNumberDirective } from '../../directives/indian-number.directive';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-new-tenders',
  standalone: true,
  imports: [CommonModule, FormsModule, IndianNumberDirective],
  templateUrl: './new-tenders.component.html',
  styleUrl: './new-tenders.component.css'
})
export class NewTendersComponent implements OnInit, OnDestroy {
  private readonly newTenderService = inject(NewTenderService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private readonly masterDataService = inject(MasterDataService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  readonly permissionService = inject(PermissionService);
  private pendingEditTenderId: number | null = null;

  readonly PAGE_KEY = Constants.PAGE_KEYS.NEW_TENDERS;
  readonly ICONS = Constants.ICONS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly emdStatusOptions = Constants.TENDERS_DEPOSITS.EMD_STATUS_OPTIONS;
  readonly submissionStatusOptions = Constants.TENDERS_DEPOSITS.SUBMISSION_STATUS_OPTIONS;
  readonly resultOptions = Constants.TENDERS_DEPOSITS.TENDER_RESULT_OPTIONS;
  readonly positionOptions = Constants.TENDERS_DEPOSITS.OUR_POSITION_OPTIONS;

  tenders: NewTender[] = [];
  reminders: SubmissionReminder[] = [];
  summary: NewTenderSummary = {
    totalEntries: 0,
    totalFilled: 0,
    notSubmittedCount: 0,
    awarded: 0,
    notAwarded: 0,
    resultPending: 0,
    awardPercentage: 0,
    notAwardedEmdPendingCount: 0,
    notAwardedEmdPendingAmount: 0
  };

  departments: DepartmentMaster[] = [];
  relatedTos: RelatedToMaster[] = [];
  refPersons: RefPersonMaster[] = [];

  searchQuery = '';
  resultFilter = 'ALL';
  emdFilter = 'ALL';
  isLoading = false;
  isExporting = false;

  // Add/Edit Modal
  showModal = false;
  isEditMode = false;
  isSaving = false;
  form: NewTender = this.emptyForm();

  // Excel Upload Preview Modal
  showImportModal = false;
  importFile: File | null = null;
  importPreview: TenderImportPreviewResponse | null = null;
  isPreviewLoading = false;
  isConfirmingImport = false;

  ngOnInit(): void {
    this.route.queryParams.subscribe(params => {
      const idNum = Number(params['editId']);
      if (idNum > 0) {
        this.pendingEditTenderId = idNum;
        if (this.tenders.length > 0) {
          this.openPendingEditIfPresent();
        }
      }
    });
    this.loadTenders();
    this.loadMasters();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.NEW_TENDERS, T.MASTER_DATA],
      () => {
        this.loadTenders();
        this.loadMasters();
      },
      this.PAGE_KEY
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  private openPendingEditIfPresent(): void {
    if (!this.pendingEditTenderId) return;
    const target = this.tenders.find(t => t.id === this.pendingEditTenderId);
    if (target) {
      this.pendingEditTenderId = null;
      this.openEditModal(target);
      this.router.navigate([], { queryParams: { editId: null }, queryParamsHandling: 'merge', replaceUrl: true });
    }
  }

  emptyForm(): NewTender {
    return {
      departmentName: '',
      dateOfSub: '',
      packageNo: '',
      noticeNo: '',
      tenderId: '',
      nameOfWork: '',
      relatedTo: '',
      refPerson: '',
      tenderFeeNo: '',
      tenderFee: undefined,
      tfDdInFavourOf: '',
      emdNo: '',
      emdAmt: undefined,
      emdDdInFavourOf: '',
      emdStatus: 'Pending',
      emdValidityDate: '',
      emdReleaseDate: '',
      estimatedTenderCost: undefined,
      tenderedCost: undefined,
      aboveBelowPercentage: undefined,
      submissionStatus: 'Not Submitted',
      lastSubmissionDatetime: '',
      submittedOn: '',
      tenderResult: 'Result Pending',
      ourPosition: '',
      remarks: ''
    };
  }

  loadTenders(): void {
    this.isLoading = true;
    this.newTenderService.getAll().subscribe({
      next: res => {
        this.tenders = res.data || [];
        this.summary = res.summary || this.summary;
        this.reminders = res.reminders || [];
        this.isLoading = false;
        this.openPendingEditIfPresent();
      },
      error: () => {
        this.isLoading = false;
      }
    });
  }

  loadMasters(): void {
    this.masterDataService.getAllDepartmentMasters().subscribe({ next: d => this.departments = d || [] });
    this.masterDataService.getAllRelatedToMasters().subscribe({ next: r => this.relatedTos = r || [] });
    this.masterDataService.getAllRefPersonMasters().subscribe({ next: r => this.refPersons = r || [] });
  }

  get filteredTenders(): NewTender[] {
    const q = this.searchQuery.trim().toLowerCase();
    return this.tenders.filter(t => {
      const res = (t.tenderResult || 'Result Pending').toLowerCase();
      const emdSt = (t.emdStatus || 'Pending').toLowerCase();

      let matchResult = true;
      if (this.resultFilter === 'NOT_AWARDED_EMD_PENDING') {
        matchResult = res === 'not awarded' && emdSt === 'pending';
      } else if (this.resultFilter !== 'ALL') {
        matchResult = res === this.resultFilter.toLowerCase();
      }
      if (!matchResult) return false;

      if (this.emdFilter !== 'ALL' && emdSt !== this.emdFilter.toLowerCase()) {
        return false;
      }
      if (!q) return true;
      return (t.tenderId || '').toLowerCase().includes(q)
        || (t.departmentName || '').toLowerCase().includes(q)
        || (t.packageNo || '').toLowerCase().includes(q)
        || (t.noticeNo || '').toLowerCase().includes(q)
        || (t.nameOfWork || '').toLowerCase().includes(q)
        || (t.ourPosition || '').toLowerCase().includes(q)
        || (t.submissionStatus || '').toLowerCase().includes(q);
    });
  }

  get filteredEmdTotal(): number {
    return this.filteredTenders.reduce((sum, t) => sum + (Number(t.emdAmt) || 0), 0);
  }

  get notAwardedEmdPendingCount(): number {
    return this.tenders.filter(t =>
      (t.tenderResult || '').toLowerCase() === 'not awarded'
      && (t.emdStatus || 'Pending').toLowerCase() === 'pending'
    ).length;
  }

  get notAwardedEmdPendingAmount(): number {
    return this.tenders
      .filter(t =>
        (t.tenderResult || '').toLowerCase() === 'not awarded'
        && (t.emdStatus || 'Pending').toLowerCase() === 'pending'
      )
      .reduce((sum, t) => sum + (Number(t.emdAmt) || 0), 0);
  }

  get hasActiveFilters(): boolean {
    return this.resultFilter !== 'ALL' || this.emdFilter !== 'ALL' || !!this.searchQuery.trim();
  }

  clearAllFilters(): void {
    this.searchQuery = '';
    this.resultFilter = 'ALL';
    this.emdFilter = 'ALL';
  }

  get canCreate(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.CREATE);
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  get canDelete(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.DELETE);
  }

  get canExport(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EXPORT)
      || this.permissionService.can(this.PAGE_KEY, this.ACTION.VIEW);
  }

  get canUpload(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.UPLOAD);
  }

  // --- Excel Export / Import ---
  exportFilteredExcel(): void {
    if (this.isExporting) return;
    this.isExporting = true;
    this.newTenderService.exportExcel({
      resultFilter: this.resultFilter,
      emdFilter: this.emdFilter,
      search: this.searchQuery
    }).subscribe({
      next: blob => {
        this.isExporting = false;
        this.triggerBlobDownload(blob, 'New_Tenders_Export.xlsx');
      },
      error: () => {
        this.isExporting = false;
        this.toastService.error('Failed to export tenders to Excel.');
      }
    });
  }

  downloadSampleExcel(): void {
    this.newTenderService.downloadSampleTemplate().subscribe({
      next: blob => this.triggerBlobDownload(blob, 'New_Tenders_Sample_Template.xlsx'),
      error: () => this.toastService.error('Failed to download sample Excel template.')
    });
  }

  openImportModal(): void {
    this.importFile = null;
    this.importPreview = null;
    this.showImportModal = true;
  }

  closeImportModal(): void {
    this.showImportModal = false;
    this.importFile = null;
    this.importPreview = null;
  }

  onImportFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    const lower = file.name.toLowerCase();
    if (!lower.endsWith('.xlsx') && !lower.endsWith('.xls')) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.EXCEL_FILE_ONLY_MSG);
      return;
    }
    this.importFile = file;
    this.runImportPreview(file);
  }

  private runImportPreview(file: File): void {
    this.isPreviewLoading = true;
    this.importPreview = null;
    this.newTenderService.previewImport(file).subscribe({
      next: res => {
        this.importPreview = res;
        this.isPreviewLoading = false;
      },
      error: () => {
        this.isPreviewLoading = false;
      }
    });
  }

  confirmExcelImport(): void {
    if (!this.importPreview || this.isConfirmingImport) return;
    const validRows = this.importPreview.rows
      .filter(r => r.status === 'VALID')
      .map(r => r.data);
    if (validRows.length === 0) {
      this.toastService.warning('No valid rows to import.');
      return;
    }
    this.isConfirmingImport = true;
    this.newTenderService.confirmImport(validRows).subscribe({
      next: res => {
        this.isConfirmingImport = false;
        this.toastService.success(res.message);
        this.closeImportModal();
        this.loadTenders();
      },
      error: () => {
        this.isConfirmingImport = false;
      }
    });
  }

  private triggerBlobDownload(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  }

  // --- Add / Edit Tender Modal ---
  openCreateModal(): void {
    this.isEditMode = false;
    this.form = this.emptyForm();
    this.showModal = true;
  }

  openEditModal(tender: NewTender): void {
    this.isEditMode = true;
    this.form = {
      ...tender,
      emdStatus: tender.emdStatus || 'Pending',
      submissionStatus: tender.submissionStatus || 'Not Submitted',
      tenderResult: tender.tenderResult || 'Result Pending',
      lastSubmissionDatetime: this.toDateTimeLocalInput(tender.lastSubmissionDatetime),
      submittedOn: this.toDateTimeLocalInput(tender.submittedOn)
    };
    this.showModal = true;
  }

  openEditByReminder(reminder: SubmissionReminder): void {
    const found = this.tenders.find(t => t.id === reminder.id);
    if (found) {
      this.openEditModal(found);
    }
  }

  closeModal(): void {
    this.showModal = false;
  }

  private toDateTimeLocalInput(value?: string): string {
    if (!value) return '';
    return value.length >= 16 ? value.slice(0, 16) : value;
  }

  onSubmissionStatusChange(): void {
    if (this.form.submissionStatus !== 'Submitted') {
      this.form.submittedOn = '';
      this.form.tenderResult = 'Result Pending';
      this.form.ourPosition = '';
    }
  }

  onEmdStatusChange(): void {
    if (this.form.emdStatus === 'NA') {
      this.form.emdValidityDate = '';
      this.form.emdReleaseDate = '';
    } else if (this.form.emdStatus !== 'Released') {
      this.form.emdReleaseDate = '';
    }
  }

  onResultChange(): void {
    if (this.form.tenderResult !== 'Not Awarded') {
      this.form.ourPosition = '';
    }
  }

  onCostChange(): void {
    const est = Number(this.form.estimatedTenderCost) || 0;
    const ted = Number(this.form.tenderedCost) || 0;
    if (est > 0 && ted > 0) {
      this.form.aboveBelowPercentage = Number((((ted - est) / est) * 100).toFixed(2));
    }
  }

  onPctChange(): void {
    const est = Number(this.form.estimatedTenderCost) || 0;
    const pct = Number(this.form.aboveBelowPercentage);
    if (est > 0 && !Number.isNaN(pct)) {
      this.form.tenderedCost = Number((est * (1 + pct / 100)).toFixed(2));
    }
  }

  async saveTender(): Promise<void> {
    if (!this.form.departmentName?.trim()) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.DEPARTMENT_NAME_REQUIRED);
      return;
    }
    if (!this.form.tenderId?.trim()) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.TENDER_ID_REQUIRED);
      return;
    }
    if (this.form.submissionStatus === 'Submitted' && !this.form.submittedOn) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.SUBMITTED_ON_REQUIRED_MSG);
      return;
    }
    if (this.form.submissionStatus !== 'Submitted' && this.form.tenderResult && this.form.tenderResult !== 'Result Pending') {
      this.toastService.error(Constants.TENDERS_DEPOSITS.RESULT_REQUIRES_SUBMISSION_MSG);
      return;
    }
    if (this.form.emdStatus === 'Released' && !this.form.emdReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.EMD_RELEASE_DATE_REQUIRED_MSG);
      return;
    }
    if (this.form.tenderResult === 'Awarded' && !this.form.awardedProjectId) {
      const confirmed = await this.confirmDialog.confirm({
        title: Constants.CONFIRM_DIALOG.AWARD_TITLE,
        message: this.form.savedProjectId
          ? `${Constants.TENDERS_DEPOSITS.AWARD_CONFIRM_MSG} Previously saved bills, approvals, SD, and RM data will be restored.`
          : Constants.TENDERS_DEPOSITS.AWARD_CONFIRM_MSG,
        confirmText: 'Yes',
        cancelText: 'Cancel',
        variant: 'primary'
      });
      if (!confirmed) {
        return;
      }
    }

    const payload: NewTender = {
      ...this.form,
      lastSubmissionDatetime: this.form.lastSubmissionDatetime || undefined,
      submittedOn: this.form.submissionStatus === 'Submitted' ? (this.form.submittedOn || undefined) : undefined
    };

    this.isSaving = true;
    const req$ = this.isEditMode && this.form.id
      ? this.newTenderService.update(this.form.id, payload)
      : this.newTenderService.create(payload);

    req$.subscribe({
      next: () => {
        this.isSaving = false;
        this.showModal = false;
        this.loadTenders();
      },
      error: () => {
        this.isSaving = false;
      }
    });
  }

  async awardAndMove(tender: NewTender): Promise<void> {
    if (!tender.id || tender.awardedProjectId) return;
    if (tender.submissionStatus !== 'Submitted') {
      this.toastService.warning(Constants.TENDERS_DEPOSITS.AWARD_REQUIRES_SUBMISSION_MSG);
      return;
    }
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.AWARD_TITLE,
      message: tender.savedProjectId
        ? `${Constants.TENDERS_DEPOSITS.AWARD_CONFIRM_MSG} Previously saved bills, approvals, SD, and RM data will be restored.`
        : Constants.TENDERS_DEPOSITS.AWARD_CONFIRM_MSG,
      confirmText: 'Yes',
      cancelText: 'Cancel',
      variant: 'primary'
    });
    if (!confirmed) {
      return;
    }
    this.newTenderService.awardAndMove(tender.id).subscribe({
      next: () => {
        this.loadTenders();
      }
    });
  }

  async deleteTender(tender: NewTender): Promise<void> {
    if (!tender.id) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: `Delete Tender #${tender.tenderId}?`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.newTenderService.delete(tender.id).subscribe({
      next: () => this.loadTenders()
    });
  }

  goToProjects(): void {
    this.router.navigate(['/projects']);
  }

  getResultClass(result?: string): string {
    if (result === 'Awarded') return 'nt-badge awarded';
    if (result === 'Not Awarded') return 'nt-badge not-awarded';
    return 'nt-badge pending';
  }
}
