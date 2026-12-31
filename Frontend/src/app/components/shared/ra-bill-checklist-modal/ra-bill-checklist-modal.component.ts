import { Component, EventEmitter, Input, OnChanges, Output, SimpleChanges, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Project, ProjectService, RaBill, RaBillRateSettings } from '../../../services/project.service';
import { RaBillService } from '../../../services/ra-bill.service';
import { ToastService } from '../../../services/toast.service';
import { PermissionService } from '../../../services/permission.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { IndianNumberDirective } from '../../../directives/indian-number.directive';
import { Constants } from '../../../utils/constant';

@Component({
  selector: 'app-ra-bill-checklist-modal',
  standalone: true,
  imports: [CommonModule, FormsModule, IndianNumberDirective],
  templateUrl: './ra-bill-checklist-modal.component.html',
  styleUrl: './ra-bill-checklist-modal.component.css'
})
export class RaBillChecklistModalComponent implements OnChanges {
  private readonly raBillService = inject(RaBillService);
  private readonly projectService = inject(ProjectService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  readonly permissionService = inject(PermissionService);

  get canEditBill(): boolean {
    return this.permissionService.can(Constants.PAGE_KEYS.RA_BILLS, Constants.ACTION_KEYS.EDIT);
  }

  get canUploadFile(): boolean {
    return this.permissionService.can(Constants.PAGE_KEYS.RA_BILLS, Constants.ACTION_KEYS.UPLOAD);
  }

  get canDeleteFile(): boolean {
    return this.permissionService.can(Constants.PAGE_KEYS.RA_BILLS, Constants.ACTION_KEYS.DELETE);
  }

  @Input() visible = false;
  @Input() mode: 'create' | 'edit' | 'view' = 'create';
  @Input() project: Project | null = null;
  @Input() bill: RaBill | null = null;
  @Input() existingBills: RaBill[] = [];

  @Output() closed = new EventEmitter<void>();
  @Output() saved = new EventEmitter<RaBill>();

  form: RaBill = {};
  pendingFile: File | null = null;
  isSaving = false;
  isSavingDefaults = false;
  isUploadingFile = false;
  previousWithheldBalance = 0;
  additionalWoAmount = 0;

  defaultRates: RaBillRateSettings = {
    cgstRate: 9,
    sgstRate: 9,
    rmRate: 5,
    tdsRate: 2,
    labourCessRate: 1,
    cgstTdsRate: 1,
    sgstTdsRate: 1
  };

  readonly statusOptions = ['Submitted', 'Pre-Audit Pending', 'Passed', 'Paid', 'Hold'];
  readonly withheldStatusOptions = Constants.TENDERS_DEPOSITS.WITHHELD_STATUS_OPTIONS;
  readonly checklistLabels = Constants.RA_BILL_CHECKLIST.LABELS;

  onWithheldStatusChange(): void {
    if (this.form.withheldStatus !== 'Released') {
      this.form.withheldReleaseDate = undefined;
    }
  }

  ngOnChanges(changes: SimpleChanges): void {
    if ((changes['visible'] || changes['bill'] || changes['project'] || changes['mode']) && this.visible) {
      this.initializeForm();
      this.loadDefaultRates();
      this.loadAdditionalWoAmount();
    }
  }

  private loadAdditionalWoAmount(): void {
    const p = this.effectiveProject;
    if (p?.approvals && p.approvals.length > 0) {
      this.additionalWoAmount = p.approvals.reduce((sum, a) => sum + (Number(a.amount) || 0), 0);
    } else {
      this.additionalWoAmount = 0;
    }
    if (p?.id) {
      this.projectService.getProjectApprovals(p.id).subscribe({
        next: (res) => {
          this.additionalWoAmount = Number(res?.additionalAmount || 0);
        },
        error: () => {
          // Keep locally computed approval sum if approvals endpoint is unavailable
        }
      });
    }
  }

  private loadDefaultRates(): void {
    this.raBillService.getDefaultRates().subscribe({
      next: (rates) => {
        if (rates) {
          this.defaultRates = {
            cgstRate: Number(rates.cgstRate ?? 9),
            sgstRate: Number(rates.sgstRate ?? 9),
            rmRate: Number(rates.rmRate ?? 5),
            tdsRate: Number(rates.tdsRate ?? 2),
            labourCessRate: Number(rates.labourCessRate ?? 1),
            cgstTdsRate: Number(rates.cgstTdsRate ?? 1),
            sgstTdsRate: Number(rates.sgstTdsRate ?? 1)
          };
          if (this.mode === 'create' && !this.hasExplicitRates(this.bill)) {
            this.applyRatesToForm(this.defaultRates, (Number(this.form.grossBillAmount) || 0) > 0);
          }
        }
      },
      error: () => {
        // Fall back silently to built-in 9/9/5/2/1/1/1 defaults
      }
    });
  }

  private hasExplicitRates(bill: RaBill | null): boolean {
    if (!bill) return false;
    return bill.cgstRate !== undefined && bill.cgstRate !== null;
  }

  private applyRatesToForm(rates: RaBillRateSettings, recalc: boolean): void {
    this.form.cgstRate = Number(rates.cgstRate);
    this.form.sgstRate = Number(rates.sgstRate);
    this.form.rmRate = Number(rates.rmRate);
    this.form.tdsRate = Number(rates.tdsRate);
    this.form.labourCessRate = Number(rates.labourCessRate);
    this.form.cgstTdsRate = Number(rates.cgstTdsRate);
    this.form.sgstTdsRate = Number(rates.sgstTdsRate);
    if (recalc) {
      this.recalculateFromGross();
    }
  }

  private initializeForm(): void {
    this.pendingFile = null;
    this.previousWithheldBalance = this.computePreviousWithheldBalance();

    if (this.bill) {
      this.form = { ...this.bill };
    } else {
      const nextSeq = this.existingBills.length + 1;
      this.form = {
        billSequenceNo: nextSeq,
        raBillNumber: this.formatOrdinalLabel(nextSeq, false),
        isFinalBill: false,
        nameOfAgency: 'K. R. SAVANI',
        nameOfWorkSnapshot: this.project?.noticeNo || this.project?.packageNo || this.project?.nameOfWork || '',
        securityDepositAmountSnapshot: this.project?.securityDepositAmount,
        fdrNoDate: this.project?.sdFdrNo || '',
        timePeriodSnapshot: this.project?.timeLimit || '',
        lastBillPaidAmount: 0,
        amountPaidUptoPreviousBills: 0,
        grossBillAmount: undefined,
        cgstRate: this.defaultRates.cgstRate,
        sgstRate: this.defaultRates.sgstRate,
        rmRate: this.defaultRates.rmRate,
        tdsRate: this.defaultRates.tdsRate,
        labourCessRate: this.defaultRates.labourCessRate,
        cgstTdsRate: this.defaultRates.cgstTdsRate,
        sgstTdsRate: this.defaultRates.sgstTdsRate,
        withheldAmount: 0,
        withheldRelease: 0,
        liquidityDamage: 0,
        invoiceSubmitted: true,
        billDeposited: false,
        status: 'Submitted'
      };
    }

    this.ensureDefaultRateValues();
    this.form.withheldStatus = this.form.withheldStatus || 'Not Released';
    if (this.form.isFinalBill) {
      this.form.withheldAmount = 0;
    }
    if (this.mode === 'create' && (!this.form.grossBillAmount || Number(this.form.grossBillAmount) === 0)) {
      const workCompleted = Number(this.effectiveProject?.workCompletedAmount) || 0;
      const prevPaid = Number(this.form.amountPaidUptoPreviousBills) || 0;
      const pendingWorkCompleted = prevPaid > 0 ? workCompleted - prevPaid : workCompleted;
      if (pendingWorkCompleted > 0) {
        this.form.grossBillAmount = pendingWorkCompleted;
        this.recalculateFromGross();
      } else {
        this.form.grossBillAmount = undefined;
      }
    }
    if (this.mode === 'create' && !this.form.dateOfBill) {
      this.form.dateOfBill = this.getTodayIsoDate();
    }
    if (this.mode === 'create' && !this.form.paidDate) {
      this.form.paidDate = this.getTodayIsoDate();
    }
    this.ensureSnapshotFallbacks();
  }

  private getTodayIsoDate(): string {
    const now = new Date();
    const yyyy = now.getFullYear();
    const mm = String(now.getMonth() + 1).padStart(2, '0');
    const dd = String(now.getDate()).padStart(2, '0');
    return `${yyyy}-${mm}-${dd}`;
  }

  private ensureDefaultRateValues(): void {
    this.form.cgstRate = this.form.cgstRate ?? this.defaultRates.cgstRate;
    this.form.sgstRate = this.form.sgstRate ?? this.defaultRates.sgstRate;
    this.form.rmRate = this.form.rmRate ?? this.defaultRates.rmRate;
    this.form.tdsRate = this.form.tdsRate ?? this.defaultRates.tdsRate;
    this.form.labourCessRate = this.form.labourCessRate ?? this.defaultRates.labourCessRate;
    this.form.cgstTdsRate = this.form.cgstTdsRate ?? this.defaultRates.cgstTdsRate;
    this.form.sgstTdsRate = this.form.sgstTdsRate ?? this.defaultRates.sgstTdsRate;
  }

  private ensureSnapshotFallbacks(): void {
    if (!this.form.nameOfWorkSnapshot && this.project) {
      this.form.nameOfWorkSnapshot = this.project.noticeNo || this.project.packageNo || this.project.nameOfWork || '';
    }
    if (this.form.securityDepositAmountSnapshot === undefined && this.project?.securityDepositAmount !== undefined) {
      this.form.securityDepositAmountSnapshot = this.project.securityDepositAmount;
    }
    if (!this.form.fdrNoDate && this.project?.sdFdrNo) {
      this.form.fdrNoDate = this.project.sdFdrNo;
    }
    if (!this.form.timePeriodSnapshot && this.project?.timeLimit) {
      this.form.timePeriodSnapshot = this.project.timeLimit;
    }
    if (!this.form.nameOfAgency) {
      this.form.nameOfAgency = 'K. R. SAVANI';
    }
  }

  private computePreviousWithheldBalance(): number {
    const currentId = this.bill?.id;
    const currentSeq = this.bill?.billSequenceNo ?? Number.MAX_SAFE_INTEGER;
    let total = 0;
    for (const b of this.existingBills || []) {
      if (currentId && b.id === currentId) {
        continue;
      }
      if (currentId && (b.billSequenceNo ?? 0) >= currentSeq) {
        continue;
      }
      total += (Number(b.withheldAmount) || 0) - (Number(b.withheldRelease) || 0);
    }
    return Math.max(0, Math.round(total));
  }

  get isReadOnly(): boolean {
    return this.mode === 'view';
  }

  get modalHeading(): string {
    const label = this.form.raBillNumber || this.formatOrdinalLabel(this.form.billSequenceNo || 1, !!this.form.isFinalBill);
    return `General Check List for Pre-Audit (${label})`;
  }

  get effectiveProject(): Project | null {
    return this.project || this.bill?.project || null;
  }

  get totalDeductions(): number {
    const withheld = this.form.isFinalBill ? 0 : (Number(this.form.withheldAmount) || 0);
    return (Number(this.form.rm5Percent) || 0)
      + (Number(this.form.tds2Percent) || 0)
      + (Number(this.form.labourCess1Percent) || 0)
      + (Number(this.form.cgst1Percent) || 0)
      + (Number(this.form.sgst1Percent) || 0)
      + withheld
      + (Number(this.form.liquidityDamage) || 0);
  }

  get calculatedUptoThisBill(): number {
    return (Number(this.form.amountPaidUptoPreviousBills) || 0) + (Number(this.form.grossBillAmount) || 0);
  }

  get baseTenderCost(): number {
    const p = this.effectiveProject;
    if (!p) return 0;
    const tendered = Number(p.tenderedCost) || 0;
    if (tendered > 0) return tendered;
    return Number(p.estimatedTenderCost) || 0;
  }

  get projectContractCost(): number {
    return this.baseTenderCost + this.additionalWoAmount;
  }

  get balanceBeforeThisBill(): number {
    return this.projectContractCost - (Number(this.form.amountPaidUptoPreviousBills) || 0);
  }

  get balanceAfterThisBill(): number {
    return this.projectContractCost - this.calculatedUptoThisBill;
  }

  get billedPercentage(): number {
    if (this.projectContractCost <= 0) return 0;
    return Math.min(100, Math.round((this.calculatedUptoThisBill / this.projectContractCost) * 100));
  }

  private readonly MAX_AMOUNT = 9999999999999999;

  get isGrossAmountInvalid(): boolean {
    const gross = Number(this.form.grossBillAmount);
    if (this.form.grossBillAmount === null || this.form.grossBillAmount === undefined) return false;
    return Number.isNaN(gross) || gross < 0 || gross > this.MAX_AMOUNT;
  }

  get isProjectCostMissing(): boolean {
    return this.projectContractCost <= 0;
  }

  get isOverProjectCost(): boolean {
    return this.calculatedUptoThisBill > this.projectContractCost;
  }

  get isSecurityDepositInvalid(): boolean {
    const sd = this.form.securityDepositAmountSnapshot;
    if (sd === null || sd === undefined) return false;
    const num = Number(sd);
    if (Number.isNaN(num) || num < 0 || num > this.MAX_AMOUNT) return true;
    return this.projectContractCost > 0 && num > this.projectContractCost;
  }

  get isWithheldReleaseMismatch(): boolean {
    if (!this.form.isFinalBill || this.isReadOnly) {
      return false;
    }
    const entered = Math.round(Number(this.form.withheldRelease) || 0);
    const available = Math.round(Number(this.previousWithheldBalance) || 0);
    return entered !== available;
  }

  get withheldReleaseWarningMessage(): string {
    if (!this.isWithheldReleaseMismatch) {
      return '';
    }
    const entered = Math.round(Number(this.form.withheldRelease) || 0);
    const available = Math.round(Number(this.previousWithheldBalance) || 0);
    const diff = Math.abs(entered - available);
    const fmt = (v: number) => v.toLocaleString(Constants.APP.LOCALE, { maximumFractionDigits: 2 });
    const tpl = entered > available
      ? Constants.MESSAGES.VALIDATION.WITHHELD_RELEASE_EXCEEDS
      : Constants.MESSAGES.VALIDATION.WITHHELD_RELEASE_MISMATCH;
    return tpl
      .replace('{{ENTERED}}', fmt(entered))
      .replace('{{AVAILABLE}}', fmt(available))
      .replace('{{DIFF}}', fmt(diff));
  }

  get validationErrorMessage(): string {
    if (this.isGrossAmountInvalid) {
      const gross = Number(this.form.grossBillAmount);
      if (gross < 0) return 'Gross Bill Amount cannot be negative.';
      return 'Gross Bill Amount exceeds the maximum supported value (16 digits).';
    }
    if (this.isSecurityDepositInvalid) {
      const sd = Number(this.form.securityDepositAmountSnapshot);
      if (sd < 0) return 'Security Deposit Amount cannot be negative.';
      if (sd > this.MAX_AMOUNT) return 'Security Deposit Amount exceeds the maximum supported value (16 digits).';
      return `Security Deposit Amount (₹${sd.toLocaleString('en-IN')}) cannot exceed Project Tender Cost (₹${this.projectContractCost.toLocaleString('en-IN')}).`;
    }
    if (this.isProjectCostMissing && (Number(this.form.grossBillAmount) || 0) > 0) {
      return 'Project Tender Cost (Cost of W.O.) is ₹0.00. Please update Tendered Cost or Estimated Cost on this project before submitting an RA Bill.';
    }
    if (this.projectContractCost > 0 && this.isOverProjectCost) {
      const maxAllowed = Math.max(0, this.balanceBeforeThisBill);
      return `Total RA Bills (₹${this.calculatedUptoThisBill.toLocaleString('en-IN')}) cannot exceed Project Tender Cost (₹${this.projectContractCost.toLocaleString('en-IN')}). Maximum allowed for this bill: ₹${maxAllowed.toLocaleString('en-IN')}.`;
    }
    return '';
  }

  onFinalBillToggle(): void {
    const seq = this.form.billSequenceNo || 1;
    this.form.raBillNumber = this.formatOrdinalLabel(seq, !!this.form.isFinalBill);
    if (this.form.isFinalBill) {
      this.form.withheldAmount = 0;
      if (!this.form.withheldRelease || Number(this.form.withheldRelease) === 0) {
        this.form.withheldRelease = this.previousWithheldBalance;
      }
      this.recalculateNetPaymentOnly();
    }
  }

  onSequenceChange(): void {
    const seq = Math.max(1, Number(this.form.billSequenceNo) || 1);
    this.form.billSequenceNo = seq;
    this.form.raBillNumber = this.formatOrdinalLabel(seq, !!this.form.isFinalBill);
  }

  get totalGstRate(): number {
    return (Number(this.form.cgstRate) || 0) + (Number(this.form.sgstRate) || 0);
  }

  resetRatesToDefault(): void {
    this.applyRatesToForm(this.defaultRates, true);
    this.toastService.success('Reset percentages to saved default rates.');
  }

  saveCurrentRatesAsDefault(): void {
    const payload: RaBillRateSettings = {
      cgstRate: Math.max(0, Number(this.form.cgstRate) || 0),
      sgstRate: Math.max(0, Number(this.form.sgstRate) || 0),
      rmRate: Math.max(0, Number(this.form.rmRate) || 0),
      tdsRate: Math.max(0, Number(this.form.tdsRate) || 0),
      labourCessRate: Math.max(0, Number(this.form.labourCessRate) || 0),
      cgstTdsRate: Math.max(0, Number(this.form.cgstTdsRate) || 0),
      sgstTdsRate: Math.max(0, Number(this.form.sgstTdsRate) || 0)
    };
    this.isSavingDefaults = true;
    this.raBillService.updateDefaultRates(payload).subscribe({
      next: (saved) => {
        this.defaultRates = { ...saved };
        this.isSavingDefaults = false;
      },
      error: () => {
        this.isSavingDefaults = false;
        this.toastService.error('Failed to save default % rates');
      }
    });
  }

  recalculateFromGross(): void {
    const gross = Math.round(Number(this.form.grossBillAmount) || 0);
    const cgstRate = Math.max(0, Number(this.form.cgstRate) || 0);
    const sgstRate = Math.max(0, Number(this.form.sgstRate) || 0);
    const rmRate = Math.max(0, Number(this.form.rmRate) || 0);
    const tdsRate = Math.max(0, Number(this.form.tdsRate) || 0);
    const cessRate = Math.max(0, Number(this.form.labourCessRate) || 0);
    const cgstTdsRate = Math.max(0, Number(this.form.cgstTdsRate) || 0);
    const sgstTdsRate = Math.max(0, Number(this.form.sgstTdsRate) || 0);

    const divisor = 1 + ((cgstRate + sgstRate) / 100);
    const netBill = Math.round(gross / divisor);
    const totalGst = gross - netBill;
    const cgstAmt = Math.round((netBill * cgstRate) / 100);
    const sgstAmt = Math.round((netBill * sgstRate) / 100);
    const rmAmt = this.form.rabFdrEnabled ? 0 : Math.round((gross * rmRate) / 100);
    const tdsAmt = Math.round((netBill * tdsRate) / 100);
    const cessAmt = Math.round((gross * cessRate) / 100);
    const cgstTdsAmt = Math.round((netBill * cgstTdsRate) / 100);
    const sgstTdsAmt = Math.round((netBill * sgstTdsRate) / 100);

    this.form.totalAmountOfCurrentRaBill = gross;
    this.form.totalRaBillAmount = gross;
    this.form.totalAmountUptoThisBill = (Number(this.form.amountPaidUptoPreviousBills) || 0) + gross;
    this.form.netBillAmount = netBill;
    this.form.totalGst = totalGst;
    this.form.cgst9Percent = cgstAmt;
    this.form.sgst9Percent = sgstAmt;
    this.form.rm5Percent = rmAmt;
    this.form.tds2Percent = tdsAmt;
    this.form.labourCess1Percent = cessAmt;
    this.form.cgst1Percent = cgstTdsAmt;
    this.form.sgst1Percent = sgstTdsAmt;

    this.recalculateNetPaymentOnly();
  }

  recalculateNetPaymentOnly(): void {
    const gross = Number(this.form.grossBillAmount) || 0;
    this.form.totalAmountOfCurrentRaBill = gross;
    this.form.totalRaBillAmount = gross;
    this.form.totalAmountUptoThisBill = (Number(this.form.amountPaidUptoPreviousBills) || 0) + gross;
    this.form.netPayment = Math.round(gross - this.totalDeductions);
  }

  switchToEditMode(): void {
    this.mode = 'edit';
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    if (file.size > Constants.FILE_UPLOAD.MAX_SIZE_BYTES) {
      this.toastService.error(Constants.FILE_UPLOAD.TOO_LARGE_MSG);
      return;
    }
    this.pendingFile = file;
  }

  uploadFileImmediately(): void {
    if (!this.form.id || !this.pendingFile) return;
    this.isUploadingFile = true;
    this.raBillService.uploadBillCopy(this.form.id, this.pendingFile).subscribe({
      next: (updated) => {
        this.form.deptRaBillCopyFile = updated.deptRaBillCopyFile;
        this.form.billFileName = updated.billFileName;
        this.form.billFileContentType = updated.billFileContentType;
        this.pendingFile = null;
        this.isUploadingFile = false;
        this.saved.emit(updated);
      },
      error: () => {
        this.isUploadingFile = false;
      }
    });
  }

  openUploadedFile(inline: boolean): void {
    if (!this.form.id) return;
    this.raBillService.downloadBillCopy(this.form.id, inline).subscribe({
      next: (blob) => {
        const typedBlob = this.form.billFileContentType
          ? new Blob([blob], { type: this.form.billFileContentType })
          : blob;
        const blobUrl = URL.createObjectURL(typedBlob);
        if (inline) {
          const opened = window.open(blobUrl, '_blank', 'noopener,noreferrer');
          if (!opened) {
            this.toastService.info('Popup blocked — please allow popups to preview this file.');
          }
          setTimeout(() => URL.revokeObjectURL(blobUrl), 60000);
          return;
        }
        const link = document.createElement('a');
        link.href = blobUrl;
        link.download = this.form.billFileName || 'ra-bill-copy.pdf';
        link.click();
        setTimeout(() => URL.revokeObjectURL(blobUrl), 10000);
      },
      error: () => this.toastService.error(Constants.FILE_UPLOAD.DOWNLOAD_FAILED_MSG)
    });
  }

  async removeUploadedFile(): Promise<void> {
    if (!this.form.id) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.REMOVE_TITLE,
      message: 'Remove the attached bill copy? This will permanently delete the stored file.',
      confirmText: 'Remove',
      variant: 'danger'
    });
    if (!confirmed) return;
    this.raBillService.removeBillCopy(this.form.id).subscribe({
      next: (updated) => {
        this.form.deptRaBillCopyFile = undefined;
        this.form.billFileName = undefined;
        this.form.billFileContentType = undefined;
        this.saved.emit(updated);
      },
      error: () => {
        // Error toast already shown by KrsService
      }
    });
  }

  saveBill(): void {
    const projectId = this.effectiveProject?.id;
    if (!projectId) {
      this.toastService.error('Please select a project first.');
      return;
    }
    if (!this.form.grossBillAmount || Number(this.form.grossBillAmount) <= 0) {
      this.toastService.warning('Please enter a valid Gross Bill Amount.');
      return;
    }
    if (this.validationErrorMessage) {
      this.toastService.error(this.validationErrorMessage);
      return;
    }
    if (this.form.withheldStatus === 'Released' && !this.form.withheldReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.WITHHELD_RELEASE_DATE_REQUIRED_MSG);
      return;
    }

    this.recalculateNetPaymentOnly();
    this.isSaving = true;

    // Exclude nested project object; backend associates via path parameter / existing bill
    const { project: _ignoredProject, ...payload } = this.form;
    const request$ = (this.mode === 'edit' && this.form.id)
      ? this.raBillService.updateBill(this.form.id, payload)
      : this.raBillService.createBill(projectId, payload);

    request$.subscribe({
      next: (savedBill) => {
        if (this.pendingFile && savedBill.id) {
          this.raBillService.uploadBillCopy(savedBill.id, this.pendingFile).subscribe({
            next: (withFile) => {
              this.isSaving = false;
              this.pendingFile = null;
              this.saved.emit(withFile);
            },
            error: () => {
              this.isSaving = false;
              this.toastService.warning('RA Bill saved, but file upload failed. You can attach it from Edit.');
              this.saved.emit(savedBill);
            }
          });
        } else {
          this.isSaving = false;
          this.saved.emit(savedBill);
        }
      },
      error: (err) => {
        this.isSaving = false;
        const msg = err?.error?.message || err?.error?.error || 'Failed to save RA Bill';
        this.toastService.error(msg);
      }
    });
  }

  close(): void {
    this.closed.emit();
  }

  printChecklist(): void {
    const proj = this.effectiveProject;
    const f = this.form;
    const fmt = (val?: number | null) => Number(val || 0).toLocaleString('en-IN', { maximumFractionDigits: 2 });
    const fmtDec = (val?: number | null) => Number(val || 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    const fmtDate = (d?: string | null) => {
      if (!d) return '';
      const parts = d.split('-');
      return parts.length === 3 ? `${parts[2]}-${parts[1]}-${parts[0]}` : d;
    };
    const esc = (s?: string | null) => String(s || '')
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

    const title = this.modalHeading;
    const withheldRow = f.isFinalBill
      ? ''
      : `<tr><td></td><td>Withheld</td><td class="colon"></td><td class="num">${fmt(f.withheldAmount)}</td></tr>`;
    const withheldReleaseRow = (f.isFinalBill || (Number(f.withheldRelease) || 0) > 0)
      ? `<tr class="bold-row"><td></td><td>WITHHELD RELEASE</td><td class="colon"></td><td class="num">${fmt(f.withheldRelease)}</td></tr>`
      : '';

    const html = `<!doctype html>
<html><head><meta charset="utf-8"><title>${esc(title)}</title>
<style>
  body { font-family: 'Times New Roman', serif; color: #000; padding: 18px 28px; margin: 0; font-size: 13px; }
  h2 { text-align: center; text-decoration: underline; margin: 0 0 10px 0; font-size: 18px; }
  table { width: 100%; border-collapse: collapse; }
  td { border: 1px solid #000; padding: 4px 8px; vertical-align: top; }
  .sr { width: 32px; text-align: center; }
  .lbl { width: 46%; }
  .colon { width: 22px; text-align: center; }
  .num { text-align: right; font-variant-numeric: tabular-nums; }
  .bold-row td { font-weight: bold; }
  .right-lbl { text-align: right; font-weight: bold; }
  @media print { body { padding: 8px 14px; } }
</style></head><body>
<h2>${esc(title)}</h2>
<table>
  <tr><td class="sr">1</td><td class="lbl">Name of work</td><td class="colon">:</td><td><strong>${esc(f.nameOfWorkSnapshot || proj?.noticeNo || proj?.nameOfWork)}</strong></td></tr>
  <tr><td class="sr">2</td><td>Tender ID No.</td><td class="colon">:</td><td>${esc(proj?.tenderId)}</td></tr>
  <tr><td class="sr">3</td><td>Name of Agency</td><td class="colon">:</td><td><strong>${esc(f.nameOfAgency)}</strong></td></tr>
  <tr><td class="sr">4</td><td>Date of W.O.</td><td class="colon">:</td><td>${fmtDate(proj?.workOrderDate)}</td></tr>
  <tr><td class="sr">5</td><td>${esc(this.checklistLabels.COST_OF_WO)}</td><td class="colon">:</td><td class="num">${fmtDec(this.baseTenderCost)}</td></tr>
  <tr><td class="sr">6</td><td>${esc(this.checklistLabels.ADDITIONAL_COST_OF_WO)}</td><td class="colon">:</td><td class="num">${fmtDec(this.additionalWoAmount)}</td></tr>
  <tr class="bold-row"><td class="sr">7</td><td>${esc(this.checklistLabels.TOTAL_COST_OF_WO)}</td><td class="colon">:</td><td class="num">${fmtDec(this.projectContractCost)}</td></tr>
  <tr><td class="sr">8</td><td>Date of Site Possession</td><td class="colon">:</td><td><strong>${esc(f.sitePossessionCsNo)}</strong></td></tr>
  <tr><td class="sr">9</td><td>Time Period (Months)/(Date)</td><td class="colon">:</td><td><strong>${esc(f.timePeriodSnapshot || proj?.timeLimit)}</strong></td></tr>
  <tr><td class="sr"></td><td>Extension Time Period</td><td class="colon">:</td><td>${esc(f.extensionTimePeriod)}</td></tr>
  <tr class="bold-row"><td class="sr">10</td><td colspan="3">Work Site</td></tr>
  <tr><td></td><td>Security Deposit Amount</td><td class="colon">:</td><td class="num"><strong>${fmt(f.securityDepositAmountSnapshot ?? proj?.securityDepositAmount)}</strong></td></tr>
  <tr><td></td><td>FDR. No./ Date</td><td class="colon">:</td><td>${esc(f.fdrNoDate)}</td></tr>
  <tr><td></td><td>Name of Bank</td><td class="colon">:</td><td>${esc(f.bankName)}</td></tr>
  <tr><td></td><td><strong>PAN NUMBER</strong></td><td class="colon">:</td><td><strong>${esc(f.panNumber)}</strong></td></tr>
  <tr class="bold-row"><td class="sr">11</td><td colspan="3">R.A.Bill Details</td></tr>
  <tr><td></td><td>Last Bill Paid</td><td class="colon">:</td><td class="num">${fmtDec(f.lastBillPaidAmount)}</td></tr>
  <tr><td></td><td>Date of Last Payment</td><td class="colon">:</td><td><strong>${f.dateOfLastPayment ? fmtDate(f.dateOfLastPayment) : '00/00/0000'}</strong></td></tr>
  <tr><td></td><td>Amount paid up to previous bills</td><td class="colon">:</td><td class="num">${fmtDec(f.amountPaidUptoPreviousBills)}</td></tr>
  <tr><td></td><td>Total Amount of ${esc(f.raBillNumber)}</td><td class="colon">:</td><td class="num">${fmtDec(f.grossBillAmount)}</td></tr>
  <tr class="bold-row"><td></td><td>Total Amount up to this bill</td><td class="colon">:</td><td class="num">${fmtDec(this.calculatedUptoThisBill)}</td></tr>
  <tr class="bold-row"><td></td><td>Balance Pending Cost (Cost of W.O. - Total Billed)</td><td class="colon">:</td><td class="num">${fmtDec(this.balanceAfterThisBill)}</td></tr>
  <tr class="bold-row"><td></td><td colspan="3">Details of Deduction from current bill</td></tr>
  <tr><td></td><td>Date</td><td class="colon">:</td><td><strong>${fmtDate(f.dateOfBill)}</strong></td></tr>
  <tr class="bold-row"><td></td><td>Gross Bill Amount Rs.</td><td class="colon">:</td><td class="num">${fmt(f.grossBillAmount)}</td></tr>
  <tr><td></td><td>${f.cgstRate ?? 9}% CGST Rs.</td><td class="colon">:</td><td class="num">${fmt(f.cgst9Percent)}</td></tr>
  <tr><td></td><td>${f.sgstRate ?? 9}% SGST Rs.</td><td class="colon">:</td><td class="num">${fmt(f.sgst9Percent)}</td></tr>
  <tr class="bold-row"><td></td><td class="right-lbl">TOTAL GST (${this.totalGstRate}%)</td><td class="colon"></td><td class="num">${fmt(f.totalGst)}</td></tr>
  <tr class="bold-row"><td></td><td>Net Bill Rs.</td><td class="colon"></td><td class="num">${fmt(f.netBillAmount)}</td></tr>
  <tr><td></td><td>${f.rmRate ?? 5}% RM Rs.</td><td class="colon"></td><td class="num">${fmt(f.rm5Percent)}</td></tr>
  <tr><td></td><td>${f.tdsRate ?? 2}% TDS Rs.</td><td class="colon"></td><td class="num">${fmt(f.tds2Percent)}</td></tr>
  <tr><td></td><td>${f.labourCessRate ?? 1} % LABOUR CESS</td><td class="colon"></td><td class="num">${fmt(f.labourCess1Percent)}</td></tr>
  <tr><td></td><td>${f.cgstTdsRate ?? 1} % CGST</td><td class="colon"></td><td class="num">${fmt(f.cgst1Percent)}</td></tr>
  <tr><td></td><td>${f.sgstTdsRate ?? 1} % SGST</td><td class="colon"></td><td class="num">${fmt(f.sgst1Percent)}</td></tr>
  ${withheldRow}
  <tr><td></td><td>Liquidity Damage</td><td class="colon">:</td><td class="num">${fmt(f.liquidityDamage)}</td></tr>
  <tr class="bold-row"><td></td><td>Net payment</td><td class="colon"></td><td class="num">${fmt(f.netPayment)}</td></tr>
  ${withheldReleaseRow}
  <tr><td></td><td>Remarks</td><td class="colon"></td><td>${esc(f.preAuditRemarks)}</td></tr>
</table>
</body></html>`;

    const printWin = window.open('', '_blank', 'width=900,height=1000');
    if (printWin) {
      printWin.document.open();
      printWin.document.write(html);
      printWin.document.close();
      printWin.focus();
      setTimeout(() => printWin.print(), 250);
    } else {
      this.toastService.info('Popup blocked — please allow popups to print the checklist.');
    }
  }

  private formatOrdinalLabel(seq: number, isFinal: boolean): string {
    const mod100 = seq % 100;
    let suffix = 'th';
    if (mod100 < 11 || mod100 > 13) {
      if (seq % 10 === 1) suffix = 'st';
      else if (seq % 10 === 2) suffix = 'nd';
      else if (seq % 10 === 3) suffix = 'rd';
    }
    return isFinal ? `${seq}${suffix} & Final Bill` : `${seq}${suffix} RA Bill`;
  }
}
