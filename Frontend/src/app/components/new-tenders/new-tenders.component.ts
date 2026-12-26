import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { NewTender, NewTenderService, NewTenderSummary } from '../../services/new-tender.service';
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
export class NewTendersComponent implements OnInit {
  private readonly newTenderService = inject(NewTenderService);
  private readonly masterDataService = inject(MasterDataService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly router = inject(Router);
  readonly permissionService = inject(PermissionService);

  readonly PAGE_KEY = Constants.PAGE_KEYS.NEW_TENDERS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly emdStatusOptions = Constants.TENDERS_DEPOSITS.EMD_STATUS_OPTIONS;
  readonly resultOptions = Constants.TENDERS_DEPOSITS.TENDER_RESULT_OPTIONS;
  readonly positionOptions = Constants.TENDERS_DEPOSITS.OUR_POSITION_OPTIONS;

  tenders: NewTender[] = [];
  summary: NewTenderSummary = {
    totalFilled: 0,
    awarded: 0,
    notAwarded: 0,
    resultPending: 0,
    awardPercentage: 0
  };

  departments: DepartmentMaster[] = [];
  relatedTos: RelatedToMaster[] = [];
  refPersons: RefPersonMaster[] = [];

  searchQuery = '';
  resultFilter = 'ALL';
  isLoading = false;

  showModal = false;
  isEditMode = false;
  isSaving = false;
  form: NewTender = this.emptyForm();

  ngOnInit(): void {
    this.loadTenders();
    this.loadMasters();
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
        this.isLoading = false;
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
      const matchResult = this.resultFilter === 'ALL'
        || (t.tenderResult || 'Result Pending').toLowerCase() === this.resultFilter.toLowerCase();
      if (!matchResult) return false;
      if (!q) return true;
      return (t.tenderId || '').toLowerCase().includes(q)
        || (t.departmentName || '').toLowerCase().includes(q)
        || (t.packageNo || '').toLowerCase().includes(q)
        || (t.noticeNo || '').toLowerCase().includes(q)
        || (t.nameOfWork || '').toLowerCase().includes(q)
        || (t.ourPosition || '').toLowerCase().includes(q);
    });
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

  openCreateModal(): void {
    this.isEditMode = false;
    this.form = this.emptyForm();
    this.showModal = true;
  }

  openEditModal(tender: NewTender): void {
    this.isEditMode = true;
    this.form = { ...tender };
    if (!this.form.emdStatus) this.form.emdStatus = 'Pending';
    if (!this.form.tenderResult) this.form.tenderResult = 'Result Pending';
    this.showModal = true;
  }

  closeModal(): void {
    this.showModal = false;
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

  saveTender(): void {
    if (!this.form.departmentName?.trim()) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.DEPARTMENT_NAME_REQUIRED);
      return;
    }
    if (!this.form.tenderId?.trim()) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.TENDER_ID_REQUIRED);
      return;
    }
    if (this.form.emdStatus === 'Released' && !this.form.emdReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.EMD_RELEASE_DATE_REQUIRED_MSG);
      return;
    }

    this.isSaving = true;
    const req$ = this.isEditMode && this.form.id
      ? this.newTenderService.update(this.form.id, this.form)
      : this.newTenderService.create(this.form);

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
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.AWARD_TITLE,
      message: `Mark Tender #${tender.tenderId} as Awarded and move all its data to Projects?`,
      confirmText: 'Award & Move',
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
