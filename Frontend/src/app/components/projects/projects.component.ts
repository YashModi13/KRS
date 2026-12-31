import { Component, OnDestroy, OnInit, inject, HostListener } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { CommonModule } from '@angular/common';
import { ProjectService, Project, ProjectLocation, ProjectDocument, ProjectUploadHistory, ProjectTimeLimitItem, TimeLimitUnit, RaBill, Approval } from '../../services/project.service';
import { RaBillService } from '../../services/ra-bill.service';
import { calculateLiabilityInfo, LiabilityInfo } from '../../utils/liability.util';
import { getTodayIstIso } from '../../utils/date-time.util';
import { RaBillChecklistModalComponent } from '../shared/ra-bill-checklist-modal/ra-bill-checklist-modal.component';
import { MasterDataService, DepartmentMaster, RefPersonMaster, RelatedToMaster } from '../../services/master-data.service';
import { Constants } from '../../utils/constant';
import { Subject, Subscription } from 'rxjs';
import { debounceTime } from 'rxjs/operators';

import { ToastService } from '../../services/toast.service';
import { PermissionService } from '../../services/permission.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { NewTenderService } from '../../services/new-tender.service';
import { IndianNumberDirective } from '../../directives/indian-number.directive';
import { LocalDateTimePipe } from '../../pipes/local-date-time.pipe';
import { RealtimeService } from '../../services/realtime.service';
import { ActivatedRoute, Router } from '@angular/router';

export type { TimeLimitUnit };
export type TimeLimitItem = ProjectTimeLimitItem;

@Component({
  selector: 'app-projects',
  standalone: true,
  imports: [FormsModule, CommonModule, RaBillChecklistModalComponent, IndianNumberDirective, LocalDateTimePipe],
  templateUrl: './projects.component.html',
  styleUrls: ['./projects.component.css', './projects-time-limits.css']
})
export class ProjectsComponent implements OnInit, OnDestroy {
  readonly projectService = inject(ProjectService);
  private readonly route = inject(ActivatedRoute);
  private readonly realtimeService = inject(RealtimeService);
  private queryParamSub?: Subscription;
  private wsSub?: Subscription;
  readonly raBillService = inject(RaBillService);
  readonly masterDataService = inject(MasterDataService);
  readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly newTenderService = inject(NewTenderService);
  private readonly router = inject(Router);
  readonly Constants = Constants;
  readonly PAGE_KEY = Constants.PAGE_KEYS.PROJECTS;
  readonly ICONS = Constants.ICONS;
  readonly NEW_TENDERS_PAGE = Constants.PAGE_KEYS.NEW_TENDERS;
  readonly RA_BILLS_PAGE = Constants.PAGE_KEYS.RA_BILLS;
  readonly APPROVALS_PAGE = Constants.PAGE_KEYS.APPROVALS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly emdStatusOptions = Constants.TENDERS_DEPOSITS.EMD_STATUS_OPTIONS;
  readonly withheldStatusOptions = Constants.TENDERS_DEPOSITS.WITHHELD_STATUS_OPTIONS;
  readonly depositStatusOptions = Constants.TENDERS_DEPOSITS.DEPOSIT_STATUS_OPTIONS;
  readonly rmLastConditionOptions = Constants.TENDERS_DEPOSITS.RM_LAST_CONDITION_OPTIONS;
  readonly approvalTypeOptions = Constants.TENDERS_DEPOSITS.APPROVAL_TYPE_OPTIONS;

  // Inline Approvals / Additional Amount CRUD state (Detail View)
  showApprovalForm = false;
  editingApprovalId: number | null = null;
  approvalForm: Approval = {
    approvalType: 'Additional Amount',
    approvalNumber: '',
    approvalDate: '',
    amount: undefined,
    timeLimitExtensionDate: '',
    description: '',
    status: 'Approved'
  };
  isSavingApproval = false;

  pageTitle = '';
  pageSubTitle = '';

  mode: 'list' | 'detail' | 'create' | 'edit' | 'upload' = 'list';
  activeTab: 'overview' | 'locations' | 'rabills' | 'approvals' | 'milestones' | 'team' | 'documents' = 'overview';
  projects: Project[] = [];
  selectedProject: Project | null = null;
  saveSuccess = false;
  saveAttempted = false;

  // Project Documents State
  projectDocuments: ProjectDocument[] = [];
  showUploadModal = false;
  selectedFileToUpload: File | null = null;
  uploadDocumentName = '';
  uploadNotes = '';
  isUploading = false;

  readonly Math = Math;

  // Excel Bulk Import & History State
  showExcelUploadModal = false;
  showUploadHistoryModal = false;
  excelFileToUpload: File | null = null;
  isExcelUploading = false;
  uploadResult: ProjectUploadHistory | null = null;
  parsedUploadErrors: string[] = [];
  uploadHistoryList: ProjectUploadHistory[] = [];
  selectedHistoryRecord: ProjectUploadHistory | null = null;
  selectedHistoryErrors: string[] = [];

  // Upload History Pagination State
  historyLimit = Constants.PAGINATION.DEFAULT_LIMIT;
  historyOffset = Constants.PAGINATION.DEFAULT_OFFSET;

  get paginatedUploadHistory(): ProjectUploadHistory[] {
    const sorted = [...this.uploadHistoryList].sort((a, b) => {
      const timeA = a.uploadTime ? new Date(a.uploadTime).getTime() : 0;
      const timeB = b.uploadTime ? new Date(b.uploadTime).getTime() : 0;
      return timeB - timeA; // Descending by upload time
    });
    return sorted.slice(this.historyOffset, this.historyOffset + this.historyLimit);
  }

  get historyTotalPages(): number {
    return Math.ceil(this.uploadHistoryList.length / this.historyLimit) || 1;
  }

  get historyCurrentPage(): number {
    return Math.floor(this.historyOffset / this.historyLimit) + 1;
  }

  get historyShowingText(): string {
    const total = this.uploadHistoryList.length;
    if (total === 0) {
      return 'Showing 0 of 0 records';
    }
    const start = this.historyOffset + 1;
    const end = Math.min(this.historyOffset + this.historyLimit, total);
    return `Showing ${start}–${end} of ${total} records`;
  }

  get isHistoryPrevDisabled(): boolean {
    return this.historyOffset === 0;
  }

  get isHistoryNextDisabled(): boolean {
    return this.historyOffset + this.historyLimit >= this.uploadHistoryList.length;
  }

  onHistoryLimitChange() {
    this.historyOffset = 0;
  }

  prevHistoryPage() {
    if (this.historyOffset >= this.historyLimit) {
      this.historyOffset -= this.historyLimit;
    }
  }

  nextHistoryPage() {
    if (this.historyOffset + this.historyLimit < this.uploadHistoryList.length) {
      this.historyOffset += this.historyLimit;
    }
  }

  projectData: Project = {
    workOrderNumber: '', securityDepositAmount: 0, retentionMoneyPerBill: 0, extraExcessAmount: 0
  };

  limit = 10;
  offset = 0;
  totalRecords = 0;
  isLoading = false;

  sortBy = '';
  sortDir = 'desc';
  filters: any = { status: '', workAwardedStatus: '' };

  private readonly filterSubject = new Subject<void>();
  private loadSub?: Subscription;

  // Tender ID Uniqueness Check State
  tenderIdExists = false;
  tenderIdChecking = false;
  tenderIdErrorMsg = '';
  private readonly tenderIdSubject = new Subject<string>();

  // Form Wizard & Navigation State
  formStep: number = 1;
  formViewMode: 'wizard' | 'full' = 'wizard';

  setFormStep(step: number) {
    if (step >= 1 && step <= 5) {
      this.formStep = step;
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }

  nextFormStep() {
    if (this.formStep < 5) {
      this.formStep++;
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }

  prevFormStep() {
    if (this.formStep > 1) {
      this.formStep--;
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }

  toggleFormViewMode() {
    this.formViewMode = this.formViewMode === 'wizard' ? 'full' : 'wizard';
  }

  // Master Data Autocomplete State
  departmentMasters: DepartmentMaster[] = [];
  refPersonMasters: RefPersonMaster[] = [];
  relatedToMasters: RelatedToMaster[] = [];

  showDeptDropdown = false;
  showRelatedToDropdown = false;
  showRefPersonDropdown = false;

  get filteredDepartments(): DepartmentMaster[] {
    const search = (this.projectData.departmentName || '').trim().toLowerCase();
    if (!search) return this.departmentMasters;
    return this.departmentMasters.filter(d => d.name?.toLowerCase().includes(search));
  }

  get filteredRelatedTos(): RelatedToMaster[] {
    const search = (this.projectData.relatedTo || '').trim().toLowerCase();
    if (!search) return this.relatedToMasters;
    return this.relatedToMasters.filter(r => r.name?.toLowerCase().includes(search));
  }

  get filteredRefPersons(): RefPersonMaster[] {
    const search = (this.projectData.refPerson || '').trim().toLowerCase();
    if (!search) return this.refPersonMasters;
    return this.refPersonMasters.filter(r => r.name?.toLowerCase().includes(search));
  }

  loadMasterData() {
    this.masterDataService.getAllDepartmentMasters().subscribe({
      next: (data) => this.departmentMasters = data || [],
      error: (err) => console.error('Failed to load department masters', err)
    });

    this.masterDataService.getAllRelatedToMasters().subscribe({
      next: (data) => this.relatedToMasters = data || [],
      error: (err) => console.error('Failed to load related to masters', err)
    });

    this.masterDataService.getAllRefPersonMasters().subscribe({
      next: (data) => this.refPersonMasters = data || [],
      error: (err) => console.error('Failed to load ref person masters', err)
    });
  }

  selectDepartment(dept: DepartmentMaster) {
    this.projectData.departmentName = dept.name;
    this.showDeptDropdown = false;
  }

  createDepartment(name?: string) {
    const cleanName = (name || this.projectData.departmentName || '').trim();
    if (!cleanName) {
      this.toastService.warning('Please enter a department name first.');
      return;
    }
    this.masterDataService.createDepartmentMaster({ name: cleanName }).subscribe({
      next: (created) => {
        this.toastService.success(`Created department "${created.name}"`);
        this.projectData.departmentName = created.name;
        if (!this.departmentMasters.some(d => d.id === created.id)) {
          this.departmentMasters.push(created);
        }
        this.showDeptDropdown = false;
      },
      error: () => {
        this.toastService.error('Failed to create department');
      }
    });
  }

  selectRelatedTo(rel: RelatedToMaster) {
    this.projectData.relatedTo = rel.name;
    this.showRelatedToDropdown = false;
  }

  createRelatedTo(name?: string) {
    const cleanName = (name || this.projectData.relatedTo || '').trim();
    if (!cleanName) {
      this.toastService.warning('Please enter a name first.');
      return;
    }
    this.masterDataService.createRelatedToMaster({ name: cleanName }).subscribe({
      next: (created) => {
        this.toastService.success(`Created "${created.name}"`);
        this.projectData.relatedTo = created.name;
        if (!this.relatedToMasters.some(r => r.id === created.id)) {
          this.relatedToMasters.push(created);
        }
        this.showRelatedToDropdown = false;
      },
      error: () => {
        this.toastService.error('Failed to create item');
      }
    });
  }

  selectRefPerson(ref: RefPersonMaster) {
    this.projectData.refPerson = ref.name;
    this.showRefPersonDropdown = false;
  }

  createRefPerson(name?: string) {
    const cleanName = (name || this.projectData.refPerson || '').trim();
    if (!cleanName) {
      this.toastService.warning('Please enter a reference person name first.');
      return;
    }
    this.masterDataService.createRefPersonMaster({ name: cleanName }).subscribe({
      next: (created) => {
        this.toastService.success(`Created reference person "${created.name}"`);
        this.projectData.refPerson = created.name;
        if (!this.refPersonMasters.some(r => r.id === created.id)) {
          this.refPersonMasters.push(created);
        }
        this.showRefPersonDropdown = false;
      },
      error: () => {
        this.toastService.error('Failed to create reference person');
      }
    });
  }

  onlyNumeric(event: KeyboardEvent): boolean {
    const key = event.key;
    if (event.isComposing || key === 'Backspace' || key === 'Tab' || key === 'ArrowLeft' || key === 'ArrowRight' || key === 'Delete') {
      return true;
    }
    if (!/^\d$/.test(key)) {
      event.preventDefault();
      return false;
    }
    return true;
  }

  onTenderIdInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input) {
      const sanitized = input.value.replace(/\D/g, '');
      input.value = sanitized;
      this.projectData.tenderId = sanitized;
      if (sanitized.trim()) {
        this.tenderIdSubject.next(sanitized.trim());
      } else {
        this.tenderIdExists = false;
        this.tenderIdErrorMsg = '';
      }
    }
  }

  validateTenderIdUniqueness(tenderId: string): void {
    if (!tenderId?.trim()) {
      this.tenderIdExists = false;
      this.tenderIdErrorMsg = '';
      return;
    }
    this.tenderIdChecking = true;
    this.projectService.checkTenderIdExists(tenderId.trim(), this.projectData.id).subscribe({
      next: (res) => {
        this.tenderIdChecking = false;
        if (res.exists) {
          this.tenderIdExists = true;
          this.tenderIdErrorMsg = `Tender ID "${tenderId}" already exists! Tender ID must be unique.`;
        } else {
          this.tenderIdExists = false;
          this.tenderIdErrorMsg = '';
        }
      },
      error: () => {
        this.tenderIdChecking = false;
      }
    });
  }

  onNoticeNoInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input) {
      const upper = input.value.toUpperCase();
      input.value = upper;
      this.projectData.noticeNo = upper;
    }
  }

  onFilterNoticeNoInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input) {
      const upper = input.value.toUpperCase();
      input.value = upper;
      this.filters['noticeNo'] = upper;
      this.onSearchInput();
    }
  }

  ngOnInit() {
    this.pageTitle = Constants.PROJECTS.PAGE_TITLE;
    this.pageSubTitle = Constants.PROJECTS.PAGE_SUBTITLE;

    this.filterSubject.pipe(
      debounceTime(400)
    ).subscribe(() => {
      this.applyFilters();
    });

    this.tenderIdSubject.pipe(
      debounceTime(350)
    ).subscribe(tenderId => {
      this.validateTenderIdUniqueness(tenderId);
    });

    this.loadProjects();
    this.loadMasterData();

    this.queryParamSub = this.route.queryParams.subscribe(params => {
      const openId = Number(params['openId']);
      const editId = Number(params['editId']);
      const tabParam = String(params['tab'] || '').toLowerCase();
      const validTabs = ['overview', 'locations', 'rabills', 'approvals', 'milestones', 'team', 'documents'];
      const targetTab = validTabs.includes(tabParam)
        ? (tabParam as 'overview' | 'locations' | 'rabills' | 'approvals' | 'milestones' | 'team' | 'documents')
        : 'overview';

      if (openId > 0) {
        this.viewDetails(openId, targetTab);
        this.router.navigate([], { queryParams: { openId: null, tab: null }, queryParamsHandling: 'merge', replaceUrl: true });
      } else if (editId > 0) {
        this.projectService.getProjectById(editId).subscribe({
          next: fullProject => {
            if (fullProject) {
              this.editProject(fullProject, new Event('click'));
            }
          }
        });
        this.router.navigate([], { queryParams: { editId: null }, queryParamsHandling: 'merge', replaceUrl: true });
      }
    });

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.PROJECTS, T.NEW_TENDERS, T.RA_BILLS, T.DEPOSITS, T.APPROVALS, T.MASTER_DATA],
      () => {
        this.loadMasterData();
        if (this.mode === 'list') {
          this.loadProjects();
        } else if (this.mode === 'detail' && this.selectedProject?.id) {
          const currentId = this.selectedProject.id;
          this.loadProjects();
          this.projectService.getProjectById(currentId).subscribe({
            next: fresh => {
              if (fresh && this.mode === 'detail' && this.selectedProject?.id === currentId) {
                this.selectedProject = fresh;
              }
            }
          });
          this.loadProjectDocuments(currentId);
        }
      },
      this.PAGE_KEY
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.queryParamSub?.unsubscribe();
  }

  onSearchInput() {
    this.filterSubject.next();
  }

  toggleExportMenu(event: Event) {
    event.stopPropagation();
    this.exportMenuOpen = !this.exportMenuOpen;
    this.activeFilterMenu = null;
  }

  exportData(type: string) {
    this.exportMenuOpen = false;
    if (type === 'excel') {
      this.exportExcel();
    } else {
      this.toastService.info(`Exporting data to ${type.toUpperCase()}... (Preparing file export from database)`);
    }
  }

  // --- Excel Bulk Import & History Handlers ---

  openExcelUploadModal() {
    this.excelFileToUpload = null;
    this.uploadResult = null;
    this.parsedUploadErrors = [];
    this.mode = 'upload';
    this.loadUploadHistory();
  }

  closeExcelUploadModal() {
    this.mode = 'list';
    this.excelFileToUpload = null;
  }

  onExcelFileSelected(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    const lower = file.name.toLowerCase();
    if (!lower.endsWith('.xlsx') && !lower.endsWith('.xls')) {
      this.excelFileToUpload = null;
      this.toastService.error(Constants.TENDERS_DEPOSITS.EXCEL_FILE_ONLY_MSG);
      return;
    }
    this.excelFileToUpload = file;
  }

  uploadExcelFile() {
    if (!this.excelFileToUpload) {
      this.toastService.warning('Please select an Excel file (.xlsx) first.');
      return;
    }
    this.isExcelUploading = true;
    this.uploadResult = null;
    this.parsedUploadErrors = [];

    this.projectService.uploadExcel(this.excelFileToUpload).subscribe({
      next: (res) => {
        this.isExcelUploading = false;
        this.uploadResult = res;
        if (res.errorDetails) {
          try {
            this.parsedUploadErrors = JSON.parse(res.errorDetails);
          } catch (e) {
            this.parsedUploadErrors = [res.errorDetails];
          }
        }
        if (res.successCount && res.successCount > 0) {
          this.toastService.success(`Successfully imported ${res.successCount} projects!`);
          this.loadProjects(); // Refresh list after successful import
        } else if (res.failedCount && res.failedCount > 0) {
          this.toastService.warning(`Upload completed with ${res.failedCount} failed/skipped rows.`);
        }
        this.loadUploadHistory(); // Instantly refresh full-page history table
      },
      error: (err) => {
        this.isExcelUploading = false;
        console.error('Upload failed', err);
        const errMsg = err.error?.message || err.error || err.message || 'Server processing error during Excel upload';
        this.parsedUploadErrors = [`Upload Failed: ${errMsg}`];
        this.toastService.error('Excel upload failed: ' + errMsg);
      }
    });
  }

  downloadTemplate() {
    this.projectService.downloadTemplate().subscribe({
      next: (blob) => {
        const url = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'Tender_Details_Template.xlsx';
        a.click();
        window.URL.revokeObjectURL(url);
        this.toastService.success('Template downloaded successfully');
      },
      error: (err) => {
        console.error('Failed to download template', err);
        this.toastService.error('Failed to download template');
      }
    });
  }

  exportExcel() {
    this.exportMenuOpen = false;
    this.toastService.info('Preparing streaming Excel export...');
    this.projectService.exportProjectsExcel().subscribe({
      next: (blob) => {
        const url = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'Projects_Master_Export.xlsx';
        a.click();
        window.URL.revokeObjectURL(url);
        this.toastService.success('Projects exported to Excel successfully');
      },
      error: (err) => {
        console.error('Failed to export projects', err);
        this.toastService.error('Failed to export projects to Excel');
      }
    });
  }

  openUploadHistoryModal() {
    this.mode = 'upload';
    this.loadUploadHistory();
  }

  closeUploadHistoryModal() {
    this.mode = 'list';
    this.selectedHistoryRecord = null;
    this.selectedHistoryErrors = [];
  }

  loadUploadHistory() {
    this.projectService.getUploadHistory().subscribe({
      next: (res) => {
        this.uploadHistoryList = res;
      },
      error: (err) => {
        console.error('Failed to fetch upload history', err);
      }
    });
  }

  getHistoryErrorReasonTooltip(item: ProjectUploadHistory): string {
    if (!item.errorDetails) {
      if (item.failedCount && item.failedCount > 0) {
        return `Failure / Skipped Reasons:\n• ${item.failedCount} row(s) were skipped due to duplication or invalid format.`;
      }
      return 'Upload failed. Click 🔍 Logs for detailed report.';
    }
    try {
      const parsed = JSON.parse(item.errorDetails);
      if (Array.isArray(parsed) && parsed.length > 0) {
        return `Reason for Failure / Skipped Rows:\n• ` + parsed.join('\n• ');
      }
      return `Reason for Failure:\n${item.errorDetails}`;
    } catch {
      // Ignore JSON parse error if errorDetails is plain text instead of JSON format
      return `Reason for Failure:\n${item.errorDetails}`;
    }
  }

  viewHistoryDetails(record: ProjectUploadHistory) {
    this.selectedHistoryRecord = record;
    if (record.errorDetails) {
      try {
        this.selectedHistoryErrors = JSON.parse(record.errorDetails);
      } catch {
        // Ignore JSON parse error if errorDetails is plain text instead of JSON format
        this.selectedHistoryErrors = [record.errorDetails];
      }
    } else {
      this.selectedHistoryErrors = [];
    }
  }

  downloadHistoryExport(record: ProjectUploadHistory, type: string = 'ALL') {
    if (!record.id) return;
    this.toastService.info(`Preparing ${type.toUpperCase()} records download...`);
    this.projectService.downloadUploadHistoryExport(record.id, type).subscribe({
      next: (blob) => {
        const url = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `Upload_History_${record.id}_${type.toUpperCase()}.xlsx`;
        a.click();
        window.URL.revokeObjectURL(url);
        this.toastService.success(`${type.toUpperCase()} records downloaded successfully`);
      },
      error: (err) => {
        console.error('Failed to download history export', err);
        this.toastService.error('Failed to download history export file');
      }
    });
  }

  loadProjects() {
    this.isLoading = true;
    this.loadSub?.unsubscribe();
    this.loadSub = this.projectService.getAllProjects(this.limit, this.offset, this.sortBy, this.sortDir, this.filters).subscribe({
      next: (res) => {
        this.projects = res.data;
        this.totalRecords = res.total;

        this.projects.forEach(p => {
          if (!p.status) {
            if (p.workAwardedStatus === 'Work Completed') {
              p.status = 'Completed';
            } else if (p.workAwardedStatus === 'Not') {
              p.status = 'Not Awarded';
            } else {
              p.status = 'Running';
            }
          }
        });

        this.isLoading = false;
      },
      error: (err) => {
        console.error('Failed to load projects', err);
        this.isLoading = false;
      }
    });
  }

  onSort(column: string) {
    if (this.sortBy === column) {
      this.sortDir = this.sortDir === 'asc' ? 'desc' : 'asc';
    } else {
      this.sortBy = column;
      this.sortDir = 'asc';
    }
    this.offset = 0;
    this.loadProjects();
  }

  activeFilterMenu: string | null = null;
  exportMenuOpen: boolean = false;

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: Event) {
    const target = event.target as HTMLElement;
    if (!target.closest('.autocomplete-container')) {
      this.showDeptDropdown = false;
      this.showRelatedToDropdown = false;
      this.showRefPersonDropdown = false;
    }
    this.activeFilterMenu = null;
    this.exportMenuOpen = false;
  }

  toggleFilter(column: string, event: Event) {
    event.stopPropagation();
    this.activeFilterMenu = this.activeFilterMenu === column ? null : column;
  }

  applyFilters() {
    this.activeFilterMenu = null;
    this.offset = 0;
    this.loadProjects();
  }

  clearFilter(column: string) {
    delete this.filters[column];
    delete this.filters[column + 'Min'];
    delete this.filters[column + 'Max'];
    this.applyFilters();
  }

  onFilterChange(column: string, event: any) {
    this.filters[column] = event.target.value;
  }

  get showingText() {
    if (this.totalRecords === 0) return 'Showing 0 to 0 of 0';
    const currentOffset = Number(this.offset);
    const currentLimit = Number(this.limit);
    const end = Math.min(currentOffset + currentLimit, this.totalRecords);
    return `Showing ${currentOffset + 1} to ${end} of ${this.totalRecords}`;
  }

  get isPrevDisabled(): boolean {
    return Number(this.offset) <= 0;
  }

  get isNextDisabled(): boolean {
    return Number(this.offset) + Number(this.limit) >= this.totalRecords;
  }

  onLimitChange(newLimit: any) {
    this.limit = Number(newLimit);
    this.offset = 0;
    this.loadProjects();
  }

  nextPage() {
    const currentOffset = Number(this.offset);
    const currentLimit = Number(this.limit);
    if (currentOffset + currentLimit < this.totalRecords) {
      this.offset = currentOffset + currentLimit;
      this.loadProjects();
    }
  }

  prevPage() {
    const currentOffset = Number(this.offset);
    const currentLimit = Number(this.limit);
    if (currentOffset >= currentLimit) {
      this.offset = currentOffset - currentLimit;
    } else {
      this.offset = 0;
    }
    this.loadProjects();
  }


  getVariance(p: Project | null): { text: string, cls: string, icon: string, tip: string } {
    let value: number | null = null;
    if (p?.variancePct !== undefined && p?.variancePct !== null) {
      value = Number(p.variancePct);
    } else if (p?.estimatedTenderCost && p?.tenderedCost) {
      // Fallback for records not yet saved (e.g. create/edit form)
      value = ((p.tenderedCost - p.estimatedTenderCost) / p.estimatedTenderCost) * 100;
    }

    if (value === null || Number.isNaN(value)) {
      return { text: 'N/A', cls: 'variance-na', icon: '', tip: 'Estimated / tendered cost not available' };
    }
    if (Math.abs(value) < 0.005) {
      return { text: 'At Par', cls: 'variance-par', icon: '●', tip: 'Tendered cost equals estimated cost' };
    }

    const abs = Math.abs(value).toFixed(2);
    return value < 0
      ? { text: `-${abs}% Below`, cls: 'variance-below', icon: '▼', tip: `Tendered ${abs}% below estimate` }
      : { text: `+${abs}% Above`, cls: 'variance-above', icon: '▲', tip: `Tendered ${abs}% above estimate` };
  }

  setTab(tab: 'overview' | 'locations' | 'rabills' | 'approvals' | 'milestones' | 'team' | 'documents') {
    this.activeTab = tab;
    if (tab === 'documents' && this.selectedProject?.id) {
      this.loadProjectDocuments(this.selectedProject.id);
    }
  }

  viewDetails(id: number, initialTab: 'overview' | 'locations' | 'rabills' | 'approvals' | 'milestones' | 'team' | 'documents' = 'overview') {
    this.isLoading = true;
    this.projectService.getProjectById(id).subscribe({
      next: (data) => {
        this.selectedProject = data;
        this.activeTab = initialTab;
        this.mode = 'detail';
        this.isLoading = false;
        this.loadProjectDocuments(id);
      },
      error: (err) => {
        this.toastService.error('Failed to load project details');
        this.isLoading = false;
      }
    });
  }

  // --- Document Handling Methods ---
  loadProjectDocuments(projectId: number) {
    this.projectService.getProjectDocuments(projectId).subscribe({
      next: (docs) => {
        this.projectDocuments = docs;
      },
      error: () => {
        this.projectDocuments = [];
      }
    });
  }

  openUploadModal() {
    this.selectedFileToUpload = null;
    this.uploadDocumentName = '';
    this.uploadNotes = '';
    this.showUploadModal = true;
  }

  closeUploadModal() {
    this.showUploadModal = false;
    this.selectedFileToUpload = null;
    this.uploadDocumentName = '';
    this.uploadNotes = '';
  }

  onFileSelected(event: any) {
    const input = event.target as HTMLInputElement;
    const file = input?.files?.[0];
    if (input) {
      input.value = '';
    }
    if (!file) return;
    if (file.size > Constants.FILE_UPLOAD.MAX_SIZE_BYTES) {
      this.toastService.error(Constants.FILE_UPLOAD.TOO_LARGE_MSG);
      return;
    }
    const ext = (file.name.split('.').pop() || '').toLowerCase();
    if (!Constants.FILE_UPLOAD.ALLOWED_EXTENSIONS.includes(ext)) {
      this.toastService.error(Constants.FILE_UPLOAD.INVALID_TYPE_MSG);
      return;
    }
    this.selectedFileToUpload = file;
    if (!this.uploadDocumentName) {
      this.uploadDocumentName = file.name;
    }
  }

  readonly documentAcceptAttr = Constants.FILE_UPLOAD.ACCEPT_ATTR;

  isCloudDocument(doc: ProjectDocument): boolean {
    return doc.storageType === 'S3' || !!doc.locationPath?.startsWith('s3://');
  }

  canPreviewDocument(doc: ProjectDocument): boolean {
    const name = (doc.fileName || doc.documentName || '').toLowerCase();
    return name.endsWith('.pdf') || name.endsWith('.png') || name.endsWith('.jpg') || name.endsWith('.jpeg') || name.endsWith('.webp');
  }

  previewDocument(doc: ProjectDocument) {
    if (!doc.id) return;
    this.projectService.downloadProjectDocument(doc.id, true).subscribe({
      next: (blob) => {
        const blobUrl = URL.createObjectURL(blob);
        window.open(blobUrl, '_blank', 'noopener,noreferrer');
        setTimeout(() => URL.revokeObjectURL(blobUrl), 60000);
      },
      error: () => this.toastService.error(Constants.FILE_UPLOAD.DOWNLOAD_FAILED_MSG)
    });
  }

  submitUploadDocument() {
    if (!this.selectedProject?.id) {
      this.toastService.error('No project selected');
      return;
    }
    if (!this.selectedFileToUpload) {
      this.toastService.error('Please choose a file to upload');
      return;
    }

    this.isUploading = true;
    this.projectService.uploadProjectDocument(this.selectedProject.id, this.selectedFileToUpload, this.uploadDocumentName, this.uploadNotes).subscribe({
      next: (newDoc) => {
        this.isUploading = false;
        this.closeUploadModal();
        this.loadProjectDocuments(this.selectedProject!.id!);
      },
      error: (err) => {
        this.isUploading = false;
      }
    });
  }

  downloadDocument(doc: ProjectDocument) {
    if (!doc.id) return;
    this.projectService.downloadProjectDocument(doc.id, false).subscribe({
      next: (blob) => {
        const blobUrl = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = blobUrl;
        link.download = doc.fileName || doc.documentName || 'document';
        link.click();
        setTimeout(() => URL.revokeObjectURL(blobUrl), 10000);
      },
      error: () => this.toastService.error(Constants.FILE_UPLOAD.DOWNLOAD_FAILED_MSG)
    });
  }

  async deleteDocument(docId: number | undefined, event: Event) {
    event.stopPropagation();
    if (!docId) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: 'Are you sure you want to delete this document?',
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (confirmed) {
      this.projectService.deleteProjectDocument(docId).subscribe({
        next: () => {
          if (this.selectedProject?.id) {
            this.loadProjectDocuments(this.selectedProject.id);
          }
        }
      });
    }
  }

  getPhysicalProgress(project: Project | null): number {
    if (!project?.locations?.length) return 0;
    const total = project.locations.reduce((acc, loc) => acc + (loc.physicalProgress || 0), 0);
    return Math.round(total / project.locations.length);
  }

  getFinancialProgress(project: Project | null): number {
    if (!project?.tenderedCost || project.tenderedCost <= 0) return 0;
    const totalPaid = (project.raBills || [])
      .filter(b => b.status === 'Paid' || b.billDeposited || b.status === 'paid')
      .reduce((acc, b) => acc + (b.netPayment || b.grossBillAmount || 0), 0);
    const pct = Math.round((totalPaid / project.tenderedCost) * 100);
    return Math.min(pct, 100);
  }

  getDaysRemaining(endDateStr?: string): { days: number, label: string, isOverdue: boolean } | null {
    if (!endDateStr) return null;
    const end = new Date(endDateStr).getTime();
    const now = Date.now();
    const diffDays = Math.ceil((end - now) / (1000 * 3600 * 24));
    if (diffDays < 0) {
      return { days: Math.abs(diffDays), label: `${Math.abs(diffDays)} Days Overdue`, isOverdue: true };
    } else {
      return { days: diffDays, label: `${diffDays} Days Remaining`, isOverdue: false };
    }
  }

  getTotalRaBilled(project: Project | null): number {
    return project?.raBills?.reduce((acc, b) => acc + (b.grossBillAmount || 0), 0) ?? 0;
  }

  getTotalRaPaid(project: Project | null): number {
    return project?.raBills?.reduce((acc, b) => acc + (b.netPayment || 0), 0) ?? 0;
  }

  getTotalRaWithheldBalance(project: Project | null): number {
    return project?.raBills?.reduce((acc, b) => acc + (Number(b.withheldAmount) || 0) - (Number(b.withheldRelease) || 0), 0) ?? 0;
  }

  getRaBillTotalDeductions(bill: RaBill): number {
    return (Number(bill.rm5Percent) || 0)
      + (Number(bill.tds2Percent) || 0)
      + (Number(bill.labourCess1Percent) || 0)
      + (Number(bill.cgst1Percent) || 0)
      + (Number(bill.sgst1Percent) || 0)
      + (Number(bill.withheldAmount) || 0)
      + (Number(bill.liquidityDamage) || 0);
  }

  // --- Pre-Audit RA Bill Checklist Modal State ---
  showRaBillModal = false;
  raBillModalMode: 'create' | 'edit' | 'view' = 'create';
  editingRaBill: RaBill | null = null;

  openAddRaBillModal(): void {
    if (!this.selectedProject?.id) return;
    this.raBillService.getNextTemplate(this.selectedProject.id).subscribe({
      next: (template) => {
        this.editingRaBill = template;
        this.raBillModalMode = 'create';
        this.showRaBillModal = true;
      },
      error: () => this.toastService.error('Failed to prepare new RA bill checklist')
    });
  }

  openRaBillChecklistModal(bill: RaBill, mode: 'view' | 'edit'): void {
    this.editingRaBill = bill;
    this.raBillModalMode = mode;
    this.showRaBillModal = true;
  }

  closeRaBillModal(): void {
    this.showRaBillModal = false;
    this.editingRaBill = null;
  }

  onRaBillSaved(): void {
    this.showRaBillModal = false;
    this.editingRaBill = null;
    if (this.selectedProject?.id) {
      this.reloadSelectedProjectRaBills(this.selectedProject.id);
    }
  }

  async deleteRaBillRecord(bill: RaBill): Promise<void> {
    if (!bill.id) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: `Delete ${bill.raBillNumber || 'this RA Bill'}? Cumulative totals for subsequent bills will recalculate automatically.`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.raBillService.deleteBill(bill.id).subscribe({
      next: () => {
        if (this.selectedProject?.id) {
          this.reloadSelectedProjectRaBills(this.selectedProject.id);
        }
      },
      error: () => this.toastService.error('Failed to delete RA bill')
    });
  }

  viewRaBillCopy(bill: RaBill): void {
    if (!bill.id) return;
    this.raBillService.downloadBillCopy(bill.id, true).subscribe({
      next: (blob) => {
        const typedBlob = bill.billFileContentType
          ? new Blob([blob], { type: bill.billFileContentType })
          : blob;
        const blobUrl = URL.createObjectURL(typedBlob);
        const opened = window.open(blobUrl, '_blank', 'noopener,noreferrer');
        if (!opened) {
          this.toastService.info('Popup blocked — please allow popups to preview this file.');
        }
        setTimeout(() => URL.revokeObjectURL(blobUrl), 60000);
      },
      error: () => this.toastService.error(Constants.FILE_UPLOAD.DOWNLOAD_FAILED_MSG)
    });
  }

  onProjectRaBillFileUpload(bill: RaBill, event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file || !bill.id) return;
    if (file.size > Constants.FILE_UPLOAD.MAX_SIZE_BYTES) {
      this.toastService.error(Constants.FILE_UPLOAD.TOO_LARGE_MSG);
      return;
    }
    this.raBillService.uploadBillCopy(bill.id, file).subscribe({
      next: () => {
        if (this.selectedProject?.id) {
          this.reloadSelectedProjectRaBills(this.selectedProject.id);
        }
      },
      error: () => {
        // Error toast already shown by KrsService
      }
    });
  }

  private reloadSelectedProjectRaBills(projectId: number): void {
    this.raBillService.getByProject(projectId).subscribe({
      next: (bills) => {
        if (this.selectedProject && this.selectedProject.id === projectId) {
          this.selectedProject = { ...this.selectedProject, raBills: bills || [] };
        }
      }
    });
  }

  openCreateMode() {
    this.loadMasterData();
    this.formStep = 1;
    this.saveAttempted = false;
    this.tenderIdExists = false;
    this.tenderIdChecking = false;
    this.tenderIdErrorMsg = '';
    this.projectData = {
      workOrderNumber: '', departmentName: '', tenderId: '', noticeNo: '', nameOfWork: '',
      relatedTo: '', refPerson: '', workAwardedStatus: 'Running', estimatedTenderCost: 0,
      tenderedCost: 0, securityDepositAmount: 0, retentionMoneyPerBill: 0, extraExcessAmount: 0,
      emdStatus: 'Pending', withheldStatus: 'Not Released',
      sdReleased: false, sdReleaseDate: null,
      rmFirstPercent: 2.5, rmFirstStatus: 'Pending', rmFirstReleaseCondition: '', rmFirstDueDate: null, rmFirstAmount: null, rmFirstReleaseDate: null,
      rmLastPercent: 2.5, rmLastStatus: 'Pending', rmLastReleaseCondition: 'After Liability Period', rmLastDueDate: null, rmLastAmount: null, rmLastReleaseDate: null
    };
    this.initTimeLimitItemsFromProject();
    this.mode = 'create';
  }

  editProject(project: Project, event: Event) {
    event.stopPropagation();
    this.loadMasterData();
    this.formStep = 1;
    this.saveAttempted = false;
    this.tenderIdExists = false;
    this.tenderIdChecking = false;
    this.tenderIdErrorMsg = '';
    this.projectData = {
      ...project,
      liabilityPeriodMonths: project.liabilityPeriodMonths
        ?? (project.liabilityPeriodYears ? Math.round(Number(project.liabilityPeriodYears) * 12) : null),
      emdStatus: project.emdStatus || 'Pending',
      withheldStatus: project.withheldStatus || 'Not Released',
      sdReleased: !!project.sdReleased,
      rmFirstPercent: project.rmFirstPercent ?? 2.5,
      rmLastPercent: project.rmLastPercent ?? 2.5,
      rmFirstStatus: project.rmFirstStatus || 'Pending',
      rmLastStatus: project.rmLastStatus || 'Pending',
      rmLastReleaseCondition: project.rmLastReleaseCondition || 'After Liability Period'
    };
    this.initTimeLimitItemsFromProject(project);
    this.mode = 'edit';

    if (project.id) {
      this.projectService.getProjectById(project.id).subscribe({
        next: (fullProject) => {
          this.projectData = {
            ...fullProject,
            liabilityPeriodMonths: fullProject.liabilityPeriodMonths
              ?? (fullProject.liabilityPeriodYears ? Math.round(Number(fullProject.liabilityPeriodYears) * 12) : null),
            emdStatus: fullProject.emdStatus || 'Pending',
            withheldStatus: fullProject.withheldStatus || 'Not Released',
            sdReleased: !!fullProject.sdReleased,
            rmFirstPercent: fullProject.rmFirstPercent ?? 2.5,
            rmLastPercent: fullProject.rmLastPercent ?? 2.5,
            rmFirstStatus: fullProject.rmFirstStatus || 'Pending',
            rmLastStatus: fullProject.rmLastStatus || 'Pending',
            rmLastReleaseCondition: fullProject.rmLastReleaseCondition || 'After Liability Period'
          };
          this.initTimeLimitItemsFromProject(fullProject);
        }
      });
    }
  }

  async deleteProject(id: number, event: Event) {
    event.stopPropagation();
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: 'Are you sure you want to delete this project?',
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (confirmed) {
      this.projectService.deleteProject(id).subscribe({
        next: () => {
          this.loadProjects();
        },
        error: () => {
          // Error toast already shown by KrsService
        }
      });
    }
  }

  // Location sub-sites management
  showLocationModal = false;
  locationModalMode: 'add' | 'edit' = 'add';
  locationSaveAttempted = false;
  editingLocation: ProjectLocation = {};
  editingLocationIndex: number | null = null;
  editingLocationTimeLimitItems: ProjectTimeLimitItem[] = [];

  openAddLocationModal() {
    this.editingLocationIndex = null;
    this.locationSaveAttempted = false;
    this.editingLocation = {
      villageName: '', block: '', schoolId: '', schoolName: '', head: '', repairing: '',
      newAcr: '', newMdmSqm: '', newCwRmt: '', gtb: '', btb: '', cwsnToilet: '', shed: '',
      status: 'Running', physicalProgress: 0, financialProgress: 0,
      timeLimit: '', timeLimitItems: [], startDate: '', closedDate: ''
    };
    const def = Constants.TIME_LIMIT.DEFAULT_ITEM;
    this.editingLocationTimeLimitItems = [{ scope: def.scope, duration: def.duration, unit: def.unit as TimeLimitUnit }];
    this.locationModalMode = 'add';
    this.showLocationModal = true;
  }

  openEditLocationModal(loc: ProjectLocation, event: Event, index?: number) {
    event.stopPropagation();
    this.editingLocationIndex = index ?? null;
    this.locationSaveAttempted = false;
    this.editingLocation = {
      ...loc,
      timeLimitItems: loc.timeLimitItems ? loc.timeLimitItems.map(item => ({ ...item })) : []
    };
    this.initLocationTimeLimitItems(this.editingLocation);
    this.locationModalMode = 'edit';
    this.showLocationModal = true;
  }

  closeLocationModal() {
    this.showLocationModal = false;
    this.locationSaveAttempted = false;
    this.editingLocationIndex = null;
  }

  isLocationBlockMissing(): boolean {
    return !this.editingLocation?.block || this.editingLocation.block.trim().length === 0;
  }

  isLocationSchoolIdMissing(): boolean {
    return !this.editingLocation?.schoolId || this.editingLocation.schoolId.trim().length === 0;
  }

  isLocationSchoolNameMissing(): boolean {
    return !this.editingLocation?.schoolName || this.editingLocation.schoolName.trim().length === 0;
  }

  private getProjectWorkOrderDate(): string {
    return (this.getActiveProject()?.workOrderDate || '').toString().slice(0, 10);
  }

  isLocationStartDateBeforeWorkOrder(): boolean {
    const startDate = (this.editingLocation?.startDate || '').toString().slice(0, 10);
    const woDate = this.getProjectWorkOrderDate();
    if (!startDate || !woDate) {
      return false;
    }
    return startDate < woDate;
  }

  getLocationStartDateError(): string {
    const woDate = this.getProjectWorkOrderDate();
    const parts = woDate.split('-');
    const displayDate = parts.length === 3 ? `${parts[2]}-${parts[1]}-${parts[0]}` : woDate;
    return Constants.MESSAGES.VALIDATION.LOCATION_START_DATE_BEFORE_WO.replace('{{WO_DATE}}', displayDate);
  }

  private validateLocationBeforeSave(): boolean {
    this.locationSaveAttempted = true;
    const blockMissing = this.isLocationBlockMissing();
    const schoolIdMissing = this.isLocationSchoolIdMissing();
    const schoolNameMissing = this.isLocationSchoolNameMissing();
    const missingCount = [blockMissing, schoolIdMissing, schoolNameMissing].filter(Boolean).length;
    if (missingCount > 1) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.LOCATION_REQUIRED_FIELDS);
      return false;
    }
    if (blockMissing) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.LOCATION_BLOCK_REQUIRED);
      return false;
    }
    if (schoolIdMissing) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.LOCATION_SCHOOL_ID_REQUIRED);
      return false;
    }
    if (schoolNameMissing) {
      this.toastService.error(Constants.MESSAGES.VALIDATION.LOCATION_SCHOOL_NAME_REQUIRED);
      return false;
    }
    if (this.isLocationStartDateBeforeWorkOrder()) {
      this.toastService.error(this.getLocationStartDateError());
      return false;
    }
    this.editingLocation.block = this.editingLocation.block!.trim();
    this.editingLocation.schoolId = this.editingLocation.schoolId!.trim();
    this.editingLocation.schoolName = this.editingLocation.schoolName!.trim();
    return true;
  }

  recalculateProjectDatesLocally(project: Project) {
    if (project.locations && project.locations.length > 0) {
      let minStart: string | null = null;
      let maxClosed: string | null = null;

      project.locations.forEach(loc => {
        if (loc.startDate) {
          if (!minStart || loc.startDate < minStart) {
            minStart = loc.startDate;
          }
        }
        if (loc.closedDate) {
          if (!maxClosed || loc.closedDate > maxClosed) {
            maxClosed = loc.closedDate;
          }
        }
      });

      if (minStart) project.workOrderDate = minStart;
      if (maxClosed) project.completionDateActual = maxClosed;
    }
  }

  saveLocationModal() {
    if (!this.validateLocationBeforeSave()) {
      return;
    }
    this.updateEditingLocationTimeLimitSummary(false);

    if (this.mode === 'detail' && this.selectedProject?.id) {
      if (this.locationModalMode === 'add') {
        this.projectService.addLocation(this.selectedProject.id, this.editingLocation).subscribe({
          next: () => {
            this.toastService.success('Sub-site location added. Project dates & time limit auto-updated!');
            this.showLocationModal = false;
            this.editingLocationIndex = null;
            this.viewDetails(this.selectedProject!.id!);
          },
          error: () => this.toastService.error('Failed to add location')
        });
      } else if (this.editingLocation.id) {
        this.projectService.updateLocation(this.selectedProject.id, this.editingLocation.id, this.editingLocation).subscribe({
          next: () => {
            this.toastService.success('Sub-site location updated. Project dates & time limit auto-updated!');
            this.showLocationModal = false;
            this.editingLocationIndex = null;
            this.viewDetails(this.selectedProject!.id!);
          },
          error: () => this.toastService.error('Failed to update location')
        });
      }
    } else if (this.mode === 'create' || this.mode === 'edit') {
      this.projectData.locations ??= [];
      const savedCopy: ProjectLocation = {
        ...this.editingLocation,
        timeLimitItems: (this.editingLocation.timeLimitItems || []).map(item => ({ ...item }))
      };
      if (this.locationModalMode === 'add') {
        this.projectData.locations.push(savedCopy);
      } else {
        let idx = -1;
        if (this.editingLocationIndex !== null && this.editingLocationIndex >= 0 && this.editingLocationIndex < this.projectData.locations.length) {
          idx = this.editingLocationIndex;
        } else if (this.editingLocation.id !== undefined) {
          idx = this.projectData.locations.findIndex(l => l.id === this.editingLocation.id);
        }
        if (idx >= 0) {
          this.projectData.locations[idx] = savedCopy;
        }
      }
      this.recalculateProjectDatesLocally(this.projectData);
      this.updateProjectTimeLimitSummary();
      this.showLocationModal = false;
      this.editingLocationIndex = null;
    }
  }

  async deleteLocationSite(locId: number | undefined, index: number, event: Event) {
    event.stopPropagation();
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: 'Are you sure you want to remove this location sub-site?',
      confirmText: 'Remove',
      variant: 'danger'
    });
    if (!confirmed) return;

    if (this.mode === 'detail' && this.selectedProject?.id && locId) {
      this.projectService.deleteLocation(this.selectedProject.id, locId).subscribe({
        next: () => {
          this.toastService.success('Sub-site location removed. Project dates recalculated!');
          this.viewDetails(this.selectedProject!.id!);
        },
        error: () => this.toastService.error('Failed to delete location')
      });
    } else if (this.mode === 'create' || this.mode === 'edit') {
      if (this.projectData.locations) {
        this.projectData.locations.splice(index, 1);
        this.recalculateProjectDatesLocally(this.projectData);
        this.updateProjectTimeLimitSummary();
      }
    }
  }

  // Cost Auto-calculation Handlers (+/- Above/Below % basis; above-estimate costs are allowed)
  onCostChange() {
    const est = Number(this.projectData.estimatedTenderCost) || 0;
    const ted = Number(this.projectData.tenderedCost) || 0;
    if (est > 0 && ted > 0) {
      const pct = ((ted - est) / est) * 100;
      this.projectData.aboveBelowPercentage = Number(pct.toFixed(2));
    }
  }

  onAboveBelowChange() {
    const est = Number(this.projectData.estimatedTenderCost) || 0;
    const rawPct = this.projectData.aboveBelowPercentage;
    if (est <= 0 || rawPct === null || rawPct === undefined || String(rawPct).trim() === '') {
      return;
    }
    const pct = Number(rawPct);
    if (Number.isNaN(pct)) {
      return;
    }
    const ted = est * (1 + (pct / 100));
    this.projectData.tenderedCost = Number(ted.toFixed(2));
  }

  hasCostInput(): boolean {
    const est = Number(this.projectData?.estimatedTenderCost) || 0;
    const ted = Number(this.projectData?.tenderedCost) || 0;
    return est > 0 || ted > 0;
  }

  isCostAboveEstimate(): boolean {
    const est = Number(this.projectData?.estimatedTenderCost) || 0;
    const ted = Number(this.projectData?.tenderedCost) || 0;
    return est > 0 && ted > est;
  }

  isCostMissingEstimate(): boolean {
    const est = Number(this.projectData?.estimatedTenderCost) || 0;
    const ted = Number(this.projectData?.tenderedCost) || 0;
    return ted > 0 && est <= 0;
  }

  getCostDifferencePercentage(): string {
    const est = Number(this.projectData?.estimatedTenderCost) || 0;
    const ted = Number(this.projectData?.tenderedCost) || 0;
    if (est <= 0) {
      return ted > 0 ? 'N/A (Est. Cost is ₹0)' : '0.00%';
    }
    const pct = Math.abs(((ted - est) / est) * 100);
    return pct.toFixed(2) + '%';
  }

  getCostDifferenceAmount(): number {
    const est = Number(this.projectData?.estimatedTenderCost) || 0;
    const ted = Number(this.projectData?.tenderedCost) || 0;
    return Math.abs(ted - est);
  }

  formatIndianAmount(value: number | string | null | undefined): string {
    if (value === null || value === undefined || value === '') return '';
    const num = Number(value);
    if (!Number.isFinite(num)) return '';
    return new Intl.NumberFormat(Constants.APP.LOCALE, { maximumFractionDigits: 2 }).format(num);
  }

  // --- Sub-Location-wise Time Limit & Target Close Date Calculation ---
  readonly timeLimitUnits = Constants.TIME_LIMIT.UNITS;

  timeLimitItems: ProjectTimeLimitItem[] = [];

  getActiveProject(): Project | null {
    return this.mode === 'detail' ? this.selectedProject : this.projectData;
  }

  getLocationDisplayName(loc: ProjectLocation | null | undefined): string {
    if (!loc) return 'Sub-Site';
    return loc.schoolName?.trim() || loc.villageName?.trim() || loc.block?.trim() || 'Sub-Site';
  }

  getLocationEffectiveStartDate(loc?: ProjectLocation): string {
    return loc?.startDate || this.getActiveProject()?.workOrderDate || '';
  }

  addLocationTimeLimitRow() {
    this.editingLocationTimeLimitItems.push({ scope: '', duration: null, unit: 'Months' });
    this.updateEditingLocationTimeLimitSummary(true);
  }

  removeLocationTimeLimitRow(index: number) {
    if (this.editingLocationTimeLimitItems.length > 0) {
      this.editingLocationTimeLimitItems.splice(index, 1);
      this.updateEditingLocationTimeLimitSummary(true);
    }
  }

  getTimeLimitTotalYears(items?: ProjectTimeLimitItem[]): number {
    return (items || [])
      .filter(item => item.unit === 'Years' && item.duration)
      .reduce((sum, item) => sum + (Number(item.duration) || 0), 0);
  }

  getTimeLimitTotalMonths(items?: ProjectTimeLimitItem[]): number {
    return (items || [])
      .filter(item => item.unit === 'Months' && item.duration)
      .reduce((sum, item) => sum + (Number(item.duration) || 0), 0);
  }

  getTimeLimitTotalDays(items?: ProjectTimeLimitItem[]): number {
    return (items || [])
      .filter(item => item.unit === 'Days' && item.duration)
      .reduce((sum, item) => sum + (Number(item.duration) || 0), 0);
  }

  formatTimeLimitTotals(items?: ProjectTimeLimitItem[], shortForm: boolean = false): string {
    const years = this.getTimeLimitTotalYears(items);
    const months = this.getTimeLimitTotalMonths(items);
    const days = this.getTimeLimitTotalDays(items);
    const totals: string[] = [];
    if (years > 0) totals.push(shortForm ? `${years} Yr${years === 1 ? '' : 's'}` : `${years} ${years === 1 ? 'Year' : 'Years'}`);
    if (months > 0) totals.push(shortForm ? `${months} Mth${months === 1 ? '' : 's'}` : `${months} ${months === 1 ? 'Month' : 'Months'}`);
    if (days > 0) totals.push(`${days} ${days === 1 ? 'Day' : 'Days'}`);
    return totals.length > 0 ? totals.join(', ') : '0 Days';
  }

  calculateTargetDateFromItems(startDateStr: string | undefined, items?: ProjectTimeLimitItem[]): Date | null {
    if (!startDateStr) return null;
    const startDate = new Date(startDateStr);
    if (Number.isNaN(startDate.getTime())) return null;

    const totalYears = this.getTimeLimitTotalYears(items);
    const totalMonths = this.getTimeLimitTotalMonths(items);
    const totalDays = this.getTimeLimitTotalDays(items);
    if (totalYears === 0 && totalMonths === 0 && totalDays === 0) return null;

    const target = new Date(startDate);
    if (totalYears > 0) target.setFullYear(target.getFullYear() + totalYears);
    if (totalMonths > 0) target.setMonth(target.getMonth() + totalMonths);
    if (totalDays > 0) target.setDate(target.getDate() + totalDays);
    return target;
  }

  formatDisplayDate(target: Date | string | null | undefined): string {
    if (!target) return '';
    const d = typeof target === 'string' ? new Date(target) : target;
    if (Number.isNaN(d.getTime())) return '';
    const yyyy = d.getFullYear();
    const monthNames = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
    const monthStr = monthNames[d.getMonth()];
    const dd = String(d.getDate()).padStart(2, '0');
    return `${dd} ${monthStr} ${yyyy}`;
  }

  private formatIsoDate(target: Date): string {
    const yyyy = target.getFullYear();
    const mm = String(target.getMonth() + 1).padStart(2, '0');
    const dd = String(target.getDate()).padStart(2, '0');
    return `${yyyy}-${mm}-${dd}`;
  }

  getEditingLocationTargetCloseDate(): Date | null {
    const startDateStr = this.getLocationEffectiveStartDate(this.editingLocation);
    return this.calculateTargetDateFromItems(startDateStr, this.editingLocationTimeLimitItems);
  }

  getFormattedEditingLocationTargetCloseDate(): string {
    const startDateStr = this.getLocationEffectiveStartDate(this.editingLocation);
    if (!startDateStr) {
      return 'Select Site Start Date (or Work Order Date) to calculate target date';
    }
    const target = this.getEditingLocationTargetCloseDate();
    if (!target) {
      return 'Enter duration to calculate target date';
    }
    return this.formatDisplayDate(target);
  }

  private filterValidTimeLimitItems(items: ProjectTimeLimitItem[]): ProjectTimeLimitItem[] {
    return (items || []).filter(item =>
      (item.scope && item.scope.trim().length > 0) ||
      (item.duration !== null && item.duration !== undefined && Number(item.duration) > 0)
    );
  }

  private buildTimeLimitSummaryString(parts: string[], totalStr: string, targetDateStr: string): string {
    let summary = parts.join('; ');
    if (summary) {
      summary += ` (Total: ${totalStr}`;
      if (targetDateStr) {
        summary += ` | Target Close: ${targetDateStr}`;
      }
      summary += `)`;
    } else if (totalStr && totalStr !== '0 Days') {
      summary = `Total Time Limit: ${totalStr}`;
      if (targetDateStr) {
        summary += ` (Target Close: ${targetDateStr})`;
      }
    }
    return summary;
  }

  updateEditingLocationTimeLimitSummary(autoUpdateClosedDate: boolean = true) {
    const validItems = this.filterValidTimeLimitItems(this.editingLocationTimeLimitItems);
    this.editingLocation.timeLimitItems = validItems.map((item, idx) => ({
      scope: (item.scope || '').trim(),
      duration: item.duration !== null && item.duration !== undefined ? Number(item.duration) : null,
      unit: (item.unit as TimeLimitUnit) || 'Months',
      sortOrder: idx + 1
    }));

    if (validItems.length === 0) {
      this.editingLocation.timeLimit = '';
      return;
    }

    const parts = validItems
      .filter(i => i.scope?.trim() && i.duration)
      .map(i => `${i.scope.trim()} - ${i.duration} ${i.unit}`);

    const totalStr = this.formatTimeLimitTotals(validItems);
    const target = this.getEditingLocationTargetCloseDate();
    const targetDisplay = target ? this.formatDisplayDate(target) : '';
    this.editingLocation.timeLimit = this.buildTimeLimitSummaryString(parts, totalStr, targetDisplay);

    if (autoUpdateClosedDate && target) {
      this.editingLocation.closedDate = this.formatIsoDate(target);
    }
  }

  hasLocationTimeLimits(loc: ProjectLocation | null | undefined): boolean {
    if (!loc) return false;
    if (this.filterValidTimeLimitItems(loc.timeLimitItems || []).length > 0) return true;
    return !!(loc.timeLimit && loc.timeLimit.trim().length > 0);
  }

  hasAnySubLocationTimeLimits(project: Project | null | undefined): boolean {
    if (!project?.locations || project.locations.length === 0) return false;
    return project.locations.some(loc => this.hasLocationTimeLimits(loc));
  }

  private isPlaceholderTimeLimit(value: string | null | undefined): boolean {
    if (!value) return true;
    const normalized = value.trim().toLowerCase();
    return normalized === '' || normalized === '-' || normalized === 'pending' ||
      normalized === 'na' || normalized === 'n/a' || normalized === 'none' ||
      normalized === 'null' || normalized === 'tbd';
  }

  hasLegacyProjectTimeLimit(project: Project | null | undefined): boolean {
    if (!project) return false;
    if (this.hasAnySubLocationTimeLimits(project)) return false;
    if (project.timeLimitItems && project.timeLimitItems.length > 0) return true;
    return !this.isPlaceholderTimeLimit(project.timeLimit);
  }

  canCopyLegacyTimeLimitToEditingLocation(): boolean {
    const project = this.getActiveProject();
    if (!project) return false;
    const hasLegacy = (project.timeLimitItems && project.timeLimitItems.length > 0) || !this.isPlaceholderTimeLimit(project.timeLimit);
    const currentHasValues = this.filterValidTimeLimitItems(this.editingLocationTimeLimitItems).length > 0;
    return Boolean(hasLegacy && !currentHasValues);
  }

  copyLegacyTimeLimitsToEditingLocation() {
    const project = this.getActiveProject();
    if (!project) return;
    if (project.timeLimitItems && project.timeLimitItems.length > 0) {
      this.editingLocationTimeLimitItems = project.timeLimitItems.map(item => ({
        scope: item.scope || '',
        duration: item.duration ?? null,
        unit: (item.unit as TimeLimitUnit) || 'Months'
      }));
    } else if (project.timeLimit?.trim()) {
      this.editingLocationTimeLimitItems = this.parseTimeLimitString(project.timeLimit);
    }
    this.updateEditingLocationTimeLimitSummary(true);
    this.toastService.success('Legacy project time limit copied to this sub-site.');
  }

  private parseDurationTotalsFromText(text: string | undefined): { years: number; months: number; days: number } {
    const totals = { years: 0, months: 0, days: 0 };
    if (!text?.trim()) return totals;

    const totalMatch = /Total:\s*([^|)]+)/i.exec(text);
    const source = totalMatch ? totalMatch[1] : text.replace(/\(.*\)/g, '');
    const tokenRegex = /(\d+)\s*(years?|yrs?|months?|mths?|days?)/gi;
    let match: RegExpExecArray | null;
    while ((match = tokenRegex.exec(source)) !== null) {
      const value = Number.parseInt(match[1], 10);
      const unitRaw = match[2].toLowerCase();
      if (unitRaw.startsWith('year') || unitRaw.startsWith('yr')) totals.years += value;
      else if (unitRaw.startsWith('day')) totals.days += value;
      else totals.months += value;
    }
    return totals;
  }

  getLocationDurationTotals(loc: ProjectLocation | null | undefined): { years: number; months: number; days: number; approxDays: number } {
    if (!loc) return { years: 0, months: 0, days: 0, approxDays: 0 };
    const items = this.filterValidTimeLimitItems(loc.timeLimitItems || []);
    let years = 0;
    let months = 0;
    let days = 0;

    if (items.length > 0) {
      years = this.getTimeLimitTotalYears(items);
      months = this.getTimeLimitTotalMonths(items);
      days = this.getTimeLimitTotalDays(items);
    }

    if (years === 0 && months === 0 && days === 0 && loc.timeLimit?.trim()) {
      const parsed = this.parseDurationTotalsFromText(loc.timeLimit);
      years = parsed.years;
      months = parsed.months;
      days = parsed.days;
    }

    return { years, months, days, approxDays: (years * 365) + (months * 30) + days };
  }

  private formatDurationTotalsObject(totals: { years: number; months: number; days: number }, shortForm: boolean = false): string {
    const parts: string[] = [];
    if (totals.years > 0) parts.push(shortForm ? `${totals.years} Yr${totals.years === 1 ? '' : 's'}` : `${totals.years} ${totals.years === 1 ? 'Year' : 'Years'}`);
    if (totals.months > 0) parts.push(shortForm ? `${totals.months} Mth${totals.months === 1 ? '' : 's'}` : `${totals.months} ${totals.months === 1 ? 'Month' : 'Months'}`);
    if (totals.days > 0) parts.push(`${totals.days} ${totals.days === 1 ? 'Day' : 'Days'}`);
    return parts.join(', ');
  }

  getMaxTimeLimitLocationInfo(project: Project | null | undefined): {
    location: ProjectLocation;
    index: number;
    durationLabel: string;
    shortDurationLabel: string;
    approxDays: number;
    maxClosedDate: string;
  } | null {
    const locations = project?.locations || [];
    if (locations.length === 0) return null;

    let bestIndex = -1;
    let bestLoc: ProjectLocation | null = null;
    let bestTotals = { years: 0, months: 0, days: 0, approxDays: -1 };
    let bestLocClosed = '';
    let maxClosedDate = '';

    locations.forEach((loc, idx) => {
      if (loc.closedDate && (!maxClosedDate || loc.closedDate > maxClosedDate)) {
        maxClosedDate = loc.closedDate;
      }
      if (!this.hasLocationTimeLimits(loc)) return;

      const totals = this.getLocationDurationTotals(loc);
      const locClosed = loc.closedDate || '';
      const isBetter =
        bestIndex === -1 ||
        totals.approxDays > bestTotals.approxDays ||
        (totals.approxDays === bestTotals.approxDays && locClosed > bestLocClosed);

      if (isBetter) {
        bestIndex = idx;
        bestLoc = loc;
        bestTotals = totals;
        bestLocClosed = locClosed;
      }
    });

    if (!bestLoc || bestIndex < 0) return null;
    const winner: ProjectLocation = bestLoc;
    const formatted = this.formatDurationTotalsObject(bestTotals, false);
    const shortFormatted = this.formatDurationTotalsObject(bestTotals, true);
    return {
      location: winner,
      index: bestIndex,
      durationLabel: formatted || winner.timeLimit?.trim() || '',
      shortDurationLabel: shortFormatted || winner.timeLimit?.trim() || '',
      approxDays: bestTotals.approxDays,
      maxClosedDate
    };
  }

  isMaxTimeLimitLocation(project: Project | null | undefined, index: number): boolean {
    const maxInfo = this.getMaxTimeLimitLocationInfo(project);
    return maxInfo !== null && maxInfo.index === index;
  }

  getLocationTimeLimitBadge(loc: ProjectLocation): string {
    const totals = this.getLocationDurationTotals(loc);
    const formatted = this.formatDurationTotalsObject(totals, true);
    if (formatted) return formatted;
    if (loc.timeLimit?.trim()) {
      return loc.timeLimit.trim().length > 22 ? loc.timeLimit.trim().slice(0, 22) + '...' : loc.timeLimit.trim();
    }
    return '';
  }

  getLocationScopeSummary(loc: ProjectLocation): string {
    const items = this.filterValidTimeLimitItems(loc.timeLimitItems || []);
    if (items.length > 0) {
      return items
        .map(i => (i.scope?.trim() ? `${i.scope.trim()} - ${i.duration || 0} ${i.unit}` : `${i.duration || 0} ${i.unit}`))
        .join('; ');
    }
    return loc.timeLimit?.trim() || 'Not configured';
  }

  getTotalTimeLimitYears(): number {
    return this.getTimeLimitTotalYears(this.timeLimitItems);
  }

  getTotalTimeLimitMonths(): number {
    return this.getTimeLimitTotalMonths(this.timeLimitItems);
  }

  getTotalTimeLimitDays(): number {
    return this.getTimeLimitTotalDays(this.timeLimitItems);
  }

  getTargetCloseDate(): Date | null {
    if (this.projectData.completionDateActual) {
      const comp = new Date(this.projectData.completionDateActual);
      if (!Number.isNaN(comp.getTime())) return comp;
    }
    return this.calculateTargetDateFromItems(this.projectData.workOrderDate, this.timeLimitItems);
  }

  getFormattedTargetCloseDate(): string {
    const target = this.getTargetCloseDate();
    if (!target) {
      return 'Add sub-site time limits to calculate target close date';
    }
    return this.formatDisplayDate(target);
  }

  getSubLocationCountWithTimeLimits(project: Project | null | undefined): number {
    if (!project?.locations) return 0;
    return project.locations.filter(loc => this.hasLocationTimeLimits(loc)).length;
  }

  updateProjectTimeLimitSummary() {
    const maxInfo = this.getMaxTimeLimitLocationInfo(this.projectData);
    if (!maxInfo) {
      return;
    }
    const label = this.getLocationDisplayName(maxInfo.location);
    const targetStr = maxInfo.maxClosedDate ? this.formatDisplayDate(maxInfo.maxClosedDate) : '';
    const summary = targetStr
      ? `${maxInfo.durationLabel} (${label} | Target Close: ${targetStr})`
      : `${maxInfo.durationLabel} (${label})`;
    this.projectData.timeLimit = summary.length > 2000 ? summary.substring(0, 1997) + '...' : summary;
  }

  private parseSingleTimeLimitRow(trimmed: string): ProjectTimeLimitItem {
    const dashIdx = trimmed.lastIndexOf('-');
    if (dashIdx > 0) {
      const scope = trimmed.substring(0, dashIdx).trim();
      const right = trimmed.substring(dashIdx + 1).trim();
      const durMatch = /^(\d+)\s*([a-zA-Z]+)$/.exec(right);
      if (durMatch) {
        const duration = Number.parseInt(durMatch[1], 10);
        const unitRaw = durMatch[2].toLowerCase();
        let unit: TimeLimitUnit = 'Months';
        if (unitRaw.startsWith('year')) unit = 'Years';
        else if (unitRaw.startsWith('day')) unit = 'Days';
        return { scope, duration, unit };
      }
    }

    const digitsOnly = trimmed.replace(/\D/g, '');
    if (digitsOnly) {
      const duration = Number.parseInt(digitsOnly, 10);
      const lower = trimmed.toLowerCase();
      let unit: TimeLimitUnit = 'Months';
      if (lower.includes('year')) unit = 'Years';
      else if (lower.includes('day')) unit = 'Days';
      return { scope: 'General Scope', duration, unit };
    }

    return { scope: trimmed, duration: null, unit: 'Months' };
  }

  private parseTimeLimitString(timeLimitStr: string): ProjectTimeLimitItem[] {
    const cleanStr = timeLimitStr.replace(/\(Total:.*\)/i, '').trim();
    const rows = cleanStr.split(';');
    const items: ProjectTimeLimitItem[] = [];
    for (const r of rows) {
      const trimmed = r.trim();
      if (trimmed) {
        items.push(this.parseSingleTimeLimitRow(trimmed));
      }
    }
    return items.length > 0
      ? items
      : [{ scope: Constants.TIME_LIMIT.DEFAULT_ITEM.scope, duration: Constants.TIME_LIMIT.DEFAULT_ITEM.duration, unit: Constants.TIME_LIMIT.DEFAULT_ITEM.unit as TimeLimitUnit }];
  }

  private initLocationTimeLimitItems(loc: ProjectLocation) {
    if (loc.timeLimitItems && loc.timeLimitItems.length > 0) {
      this.editingLocationTimeLimitItems = loc.timeLimitItems.map(item => ({
        scope: item.scope || '',
        duration: item.duration ?? null,
        unit: (item.unit as TimeLimitUnit) || 'Months'
      }));
      return;
    }
    if (loc.timeLimit?.trim()) {
      this.editingLocationTimeLimitItems = this.parseTimeLimitString(loc.timeLimit);
      return;
    }
    const def = Constants.TIME_LIMIT.DEFAULT_ITEM;
    this.editingLocationTimeLimitItems = [{ scope: def.scope, duration: def.duration, unit: def.unit as TimeLimitUnit }];
  }

  initTimeLimitItemsFromProject(project?: Project) {
    this.timeLimitItems = [];
    if (project?.timeLimitItems && project.timeLimitItems.length > 0) {
      this.timeLimitItems = project.timeLimitItems.map(item => ({
        scope: item.scope || '',
        duration: item.duration ?? null,
        unit: (item.unit as TimeLimitUnit) || 'Months'
      }));
    } else if (project?.timeLimit?.trim() && !this.hasAnySubLocationTimeLimits(project)) {
      this.timeLimitItems = this.parseTimeLimitString(project.timeLimit);
    }
    this.updateProjectTimeLimitSummary();
  }

  isDepartmentNameMissing(): boolean {
    return !this.projectData?.departmentName || this.projectData.departmentName.toString().trim().length === 0;
  }

  isTenderIdMissing(): boolean {
    const cleaned = (this.projectData?.tenderId ?? '').toString().replace(/\D/g, '').trim();
    return cleaned.length === 0;
  }

  hasHeaderValidationError(): boolean {
    return this.isDepartmentNameMissing() || this.isTenderIdMissing() || this.tenderIdExists;
  }

  private validateTenderHeaderBeforeSave(): boolean {
    this.saveAttempted = true;
    const deptMissing = this.isDepartmentNameMissing();
    const tenderMissing = this.isTenderIdMissing();
    if (deptMissing && tenderMissing) {
      this.formStep = 1;
      this.toastService.error(Constants.MESSAGES.VALIDATION.HEADER_REQUIRED_FIELDS);
      return false;
    }
    if (deptMissing) {
      this.formStep = 1;
      this.toastService.error(Constants.MESSAGES.VALIDATION.DEPARTMENT_NAME_REQUIRED);
      return false;
    }
    if (tenderMissing) {
      this.formStep = 1;
      this.toastService.error(Constants.MESSAGES.VALIDATION.TENDER_ID_REQUIRED);
      return false;
    }
    if (this.tenderIdExists) {
      this.formStep = 1;
      this.toastService.error(this.tenderIdErrorMsg || Constants.MESSAGES.VALIDATION.DUPLICATE_TENDER_ID);
      return false;
    }
    if (this.projectData.emdStatus === 'Released' && !this.projectData.emdReleaseDate) {
      this.formStep = 2;
      this.toastService.error(Constants.TENDERS_DEPOSITS.EMD_RELEASE_DATE_REQUIRED_MSG);
      return false;
    }
    if (this.projectData.withheldStatus === 'Released' && !this.projectData.withheldReleaseDate) {
      this.formStep = 5;
      this.toastService.error(Constants.TENDERS_DEPOSITS.WITHHELD_RELEASE_DATE_REQUIRED_MSG);
      return false;
    }
    return true;
  }

  onProjectEmdStatusChange() {
    if (this.projectData.emdStatus === 'NA') {
      this.projectData.emdValidityDate = '';
      this.projectData.emdReleaseDate = '';
    } else if (this.projectData.emdStatus !== 'Released') {
      this.projectData.emdReleaseDate = '';
    }
  }

  onProjectWithheldStatusChange() {
    if (this.projectData.withheldStatus !== 'Released') {
      this.projectData.withheldReleaseDate = '';
    }
  }

  readonly sdModeOptions = Constants.TENDERS_DEPOSITS.SD_MODE_OPTIONS;
  readonly sdBgTypeOptions = Constants.TENDERS_DEPOSITS.SD_BG_TYPE_OPTIONS;
  readonly sdStatusOptions = Constants.TENDERS_DEPOSITS.SD_STATUS_OPTIONS;
  readonly dlpBasisOptions = Constants.TENDERS_DEPOSITS.DLP_BASIS_OPTIONS;
  readonly negotiationDoneOptions = Constants.TENDERS_DEPOSITS.NEGOTIATION_DONE_OPTIONS;

  onSdReleasedToggle() {
    if (!this.projectData.sdReleased) {
      this.projectData.sdReleaseDate = null;
      this.projectData.sdReturnStatus = 'Pending';
      if (this.projectData.sdStatus === 'Released') {
        this.projectData.sdStatus = 'Pending';
      }
    } else {
      this.projectData.sdReturnStatus = 'Released';
      this.projectData.sdStatus = 'Released';
    }
  }

  onSdModeChange() {
    if (this.projectData.sdMode === 'BG') {
      if (!this.projectData.sdBgType) this.projectData.sdBgType = 'FULL_BG';
      if (!this.projectData.sdBgAmount && this.projectData.securityDepositAmount) {
        this.projectData.sdBgAmount = this.projectData.securityDepositAmount;
      }
      this.recalcBgMm();
    } else {
      this.projectData.sdBgType = null;
      this.projectData.sdMmPercent = null;
      this.projectData.sdMmFdrAmount = null;
    }
  }

  recalcBgMm() {
    const bgAmt = Number(this.projectData.sdBgAmount || 0);
    if (this.projectData.sdMode === 'BG') {
      this.projectData.securityDepositAmount = bgAmt;
      if (this.projectData.sdBgType === 'BG_MM') {
        const pct = Number(this.projectData.sdMmPercent || 0);
        this.projectData.sdMmFdrAmount = Math.round((bgAmt * pct / 100) * 100) / 100;
      } else {
        this.projectData.sdMmFdrAmount = null;
      }
    }
  }

  onEmdConvertedToggle() {
    if (this.projectData.emdConvertedToSd) {
      if (this.projectData.emdStatus && this.projectData.emdStatus !== 'Converted into SD') {
        this.projectData.emdPreviousStatus = this.projectData.emdStatus;
      }
      this.projectData.emdStatus = 'Converted into SD';
      this.projectData.emdReleaseDate = '';
      if (!this.projectData.emdConversionDate) {
        this.projectData.emdConversionDate = getTodayIstIso();
      }
    } else {
      this.projectData.emdStatus = this.projectData.emdPreviousStatus || 'Pending';
      this.projectData.emdConversionDate = null;
      this.projectData.emdPreviousStatus = null;
    }
  }

  onNegAmountChange(val: any) {
    const amt = Number(val);
    const est = Number(this.projectData.estimatedTenderCost || 0);
    if (est > 0 && !Number.isNaN(amt) && amt > 0) {
      this.projectData.negotiatedAboveBelowPct = Math.round(((amt - est) * 100 / est) * 100) / 100;
    }
    this.syncNegotiationPreview();
  }

  onNegPctChange(val: any) {
    const pct = Number(val);
    const est = Number(this.projectData.estimatedTenderCost || 0);
    if (est > 0 && !Number.isNaN(pct)) {
      this.projectData.negotiatedAmount = Math.round((est * (1 + pct / 100)) * 100) / 100;
    }
    this.syncNegotiationPreview();
  }

  syncNegotiationPreview() {
    const est = Number(this.projectData.estimatedTenderCost || 0);
    const quoted = Number(this.projectData.quotedCost ?? this.projectData.tenderedCost ?? 0);
    if (this.projectData.quotedCost == null && quoted > 0) {
      this.projectData.quotedCost = quoted;
    }
    if (this.projectData.negotiationDone === 'Yes') {
      const rounds = this.projectData.negotiationRounds || [];
      const latest = rounds.length > 0 ? rounds[rounds.length - 1] : null;
      const finalAmt = Number(latest?.negotiatedAmount ?? this.projectData.negotiatedAmount ?? quoted);
      this.projectData.finalContractAmount = finalAmt;
      this.projectData.finalAboveBelowPct = est > 0 ? Math.round(((finalAmt - est) * 100 / est) * 100) / 100 : 0;
      this.projectData.negotiationReductionAmount = Math.round((quoted - finalAmt) * 100) / 100;
    } else {
      this.projectData.finalContractAmount = quoted;
      this.projectData.finalAboveBelowPct = est > 0 ? Math.round(((quoted - est) * 100 / est) * 100) / 100 : (this.projectData.aboveBelowPercentage || 0);
      this.projectData.negotiationReductionAmount = 0;
    }
  }

  addNegotiationRound() {
    if (!this.projectData.negotiationRounds) {
      this.projectData.negotiationRounds = [];
    }
    const nextNo = this.projectData.negotiationRounds.length + 1;
    this.projectData.negotiationRounds.push({
      roundNumber: nextNo,
      roundDate: getTodayIstIso(),
      letterNo: '',
      negotiatedAmount: this.projectData.negotiatedAmount || this.projectData.quotedCost || this.projectData.tenderedCost || null,
      negotiatedPct: this.projectData.negotiatedAboveBelowPct ?? null,
      reductionAmount: 0,
      remarks: ''
    });
    this.projectData.negotiationDone = 'Yes';
    this.syncNegotiationPreview();
  }

  removeNegotiationRound(idx: number) {
    if (!this.projectData.negotiationRounds) return;
    this.projectData.negotiationRounds.splice(idx, 1);
    this.projectData.negotiationRounds.forEach((r, i) => r.roundNumber = i + 1);
    this.syncNegotiationPreview();
  }

  onRoundAmountChange(idx: number) {
    const r = this.projectData.negotiationRounds?.[idx];
    if (!r) return;
    const est = Number(this.projectData.estimatedTenderCost || 0);
    const quoted = Number(this.projectData.quotedCost ?? this.projectData.tenderedCost ?? 0);
    const amt = Number(r.negotiatedAmount || 0);
    if (est > 0 && amt > 0) {
      r.negotiatedPct = Math.round(((amt - est) * 100 / est) * 100) / 100;
    }
    r.reductionAmount = amt > 0 ? Math.round((quoted - amt) * 100) / 100 : 0;
    this.syncNegotiationPreview();
  }

  onRoundPctChange(idx: number) {
    const r = this.projectData.negotiationRounds?.[idx];
    if (!r) return;
    const est = Number(this.projectData.estimatedTenderCost || 0);
    const quoted = Number(this.projectData.quotedCost ?? this.projectData.tenderedCost ?? 0);
    const pct = Number(r.negotiatedPct);
    if (est > 0 && !Number.isNaN(pct)) {
      r.negotiatedAmount = Math.round((est * (1 + pct / 100)) * 100) / 100;
      r.reductionAmount = Math.round((quoted - r.negotiatedAmount) * 100) / 100;
    }
    this.syncNegotiationPreview();
  }

  formatAboveBelowBadge(pct?: number | null): string {
    const n = Number(pct || 0);
    if (n > 0) return `+${n.toFixed(2)}% Above`;
    if (n < 0) return `${n.toFixed(2)}% Below`;
    return '0.00% At Par';
  }

  getSdRefLabel(mode?: string | null): string {
    if (mode === 'DD') return 'DD No.';
    if (mode === 'ONLINE') return 'Transaction / UTR No.';
    if (mode === 'BG') return 'BG No.';
    return 'FDR No.';
  }

  onRmStatusChange(part: 'first' | 'last') {
    if (part === 'first' && this.projectData.rmFirstStatus !== 'Received') {
      this.projectData.rmFirstReleaseDate = null;
    }
    if (part === 'last' && this.projectData.rmLastStatus !== 'Received') {
      this.projectData.rmLastReleaseDate = null;
    }
  }

  getRmTotals(project?: Project | null): { total: number; released: number; balance: number } {
    if (!project) return { total: 0, released: 0, balance: 0 };
    const billedRm = (project.raBills || []).reduce((sum, b) => sum + (Number(b.rm5Percent) || 0), 0);
    const firstPct = Number(project.rmFirstPercent ?? 2.5);
    const lastPct = Number(project.rmLastPercent ?? 2.5);
    const totalPct = firstPct + lastPct;

    let firstAmt = project.rmFirstAmount !== null && project.rmFirstAmount !== undefined
      ? Number(project.rmFirstAmount)
      : (totalPct > 0 ? Math.round((billedRm * firstPct / totalPct) * 100) / 100 : 0);
    let lastAmt = project.rmLastAmount !== null && project.rmLastAmount !== undefined
      ? Number(project.rmLastAmount)
      : Math.max(0, Math.round((billedRm - firstAmt) * 100) / 100);

    const total = firstAmt + lastAmt;
    let released = 0;
    if ((project.rmFirstStatus || '').toLowerCase() === 'received') released += firstAmt;
    if ((project.rmLastStatus || '').toLowerCase() === 'received') released += lastAmt;
    const balance = Math.max(0, total - released);
    return { total, released, balance };
  }

  autoSplitRmFromBills() {
    const billedRm = (this.projectData.raBills || []).reduce((sum, b) => sum + (Number(b.rm5Percent) || 0), 0);
    const firstPct = Number(this.projectData.rmFirstPercent ?? 2.5);
    const lastPct = Number(this.projectData.rmLastPercent ?? 2.5);
    const totalPct = firstPct + lastPct;
    if (billedRm <= 0 || totalPct <= 0) {
      this.toastService.info('No billed RM amount found yet. You can enter First RM and Last RM amounts manually.');
      return;
    }
    const firstAmt = Math.round((billedRm * firstPct / totalPct) * 100) / 100;
    const lastAmt = Math.max(0, Math.round((billedRm - firstAmt) * 100) / 100);
    this.projectData.rmFirstAmount = firstAmt;
    this.projectData.rmLastAmount = lastAmt;
  }

  isCompletedProjectStatus(status?: string): boolean {
    const s = (status || '').trim().toLowerCase();
    return s === 'completed' || s === 'work completed';
  }

  getSitesCompletionText(p?: Project | null): string {
    if (!p) return '';
    const total = p.locations && p.locations.length > 0 ? p.locations.length : (p.totalSitesCount || 0);
    if (total <= 0) return '';
    const completed = p.locations && p.locations.length > 0
      ? p.locations.filter(l => this.isLocationDone(l)).length
      : (p.completedSitesCount || 0);
    return `${completed} of ${total} sites completed`;
  }

  isLocationDone(loc?: ProjectLocation | null): boolean {
    if (!loc) return false;
    if (loc.isCompleted === true) return true;
    if (loc.isCompleted === false) return false;
    const st = (loc.status || '').trim().toLowerCase();
    return st === 'completed' || st === 'work completed' || st === 'closed';
  }

  onLocationCompletedToggle(): void {
    if (this.editingLocation.isCompleted) {
      this.editingLocation.status = 'Completed';
      if (!this.editingLocation.actualCompletionDate) {
        this.editingLocation.actualCompletionDate = this.getTodayLocalIso();
      }
    } else {
      this.editingLocation.actualCompletionDate = null;
      if (this.editingLocation.status === 'Completed') {
        this.editingLocation.status = 'Running';
      }
    }
  }

  onLocationStatusSelectChange(): void {
    const st = (this.editingLocation.status || '').trim().toLowerCase();
    if (st === 'completed' || st === 'work completed' || st === 'closed') {
      this.editingLocation.isCompleted = true;
      if (!this.editingLocation.actualCompletionDate) {
        this.editingLocation.actualCompletionDate = this.getTodayLocalIso();
      }
    } else {
      this.editingLocation.isCompleted = false;
      this.editingLocation.actualCompletionDate = null;
    }
  }

  toggleInlineLocationComplete(loc: ProjectLocation, event: Event): void {
    event.stopPropagation();
    const input = event.target as HTMLInputElement;
    const checked = input.checked;
    const compDate = checked ? (loc.actualCompletionDate || this.getTodayLocalIso()) : null;

    if (!this.selectedProject?.id || !loc.id) {
      loc.isCompleted = checked;
      loc.status = checked ? 'Completed' : 'Running';
      loc.actualCompletionDate = compDate;
      return;
    }

    this.projectService.toggleLocationCompletion(this.selectedProject.id, loc.id, checked, compDate).subscribe({
      next: res => {
        loc.isCompleted = res.location.isCompleted;
        loc.status = res.location.status;
        loc.actualCompletionDate = res.location.actualCompletionDate;
        if (this.selectedProject) {
          this.selectedProject.status = res.projectStatus;
        }
        this.toastService.success(
          checked
            ? 'Sub-location marked Completed. Time limit alert removed from Dashboard!'
            : 'Sub-location reopened. Time limit alert restored!'
        );
      },
      error: () => {
        input.checked = !checked;
        this.toastService.error('Failed to update sub-location completion status.');
      }
    });
  }

  updateInlineLocationCompletionDate(loc: ProjectLocation, dateVal: string): void {
    if (!this.selectedProject?.id || !loc.id || !this.isLocationDone(loc)) {
      loc.actualCompletionDate = dateVal || null;
      return;
    }
    this.projectService.toggleLocationCompletion(this.selectedProject.id, loc.id, true, dateVal || null).subscribe({
      next: res => {
        loc.actualCompletionDate = res.location.actualCompletionDate;
        this.toastService.success('Completion date updated.');
      },
      error: () => {
        this.toastService.error('Failed to update completion date.');
      }
    });
  }

  private getTodayLocalIso(): string {
    return getTodayIstIso();
  }

  get canRollbackToNewTender(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT)
      && this.permissionService.can(this.NEW_TENDERS_PAGE, this.ACTION.EDIT);
  }

  moveBackToNewTender() {
    if (!this.selectedProject?.id) return;
    const projectId = this.selectedProject.id;
    this.newTenderService.getRollbackPreview(projectId).subscribe({
      next: async (preview) => {
        let msg = Constants.TENDERS_DEPOSITS.ROLLBACK_CONFIRM_MSG;
        if (preview.hasProjectData && preview.warnings.length > 0) {
          msg = `This project already has saved data: ${preview.warnings.join(', ')}. It will NOT be deleted — it will stay safely saved and restore if you award this tender again. Move back to New Tender?`;
        }
        const confirmed = await this.confirmDialog.confirm({
          title: Constants.TENDERS_DEPOSITS.ROLLBACK_TITLE,
          message: msg,
          confirmText: 'Move Back',
          cancelText: 'Cancel',
          variant: 'danger'
        });
        if (!confirmed) return;
        this.newTenderService.rollbackProject(projectId).subscribe({
          next: () => {
            this.mode = 'list';
            this.selectedProject = null;
            this.router.navigate(['/new-tenders']);
          }
        });
      }
    });
  }

  getDlpBaseDate(project?: Project | null): string | null {
    if (!project) return null;
    const basis = (project.dlpCalculatedFrom || 'WORK_COMPLETION').toUpperCase();
    if (basis === 'WORK_ORDER') return project.workOrderDate || null;
    if (basis === 'SITE_POSSESSION') return project.sitePossessionDate || null;
    return project.completionDateActual || null;
  }

  getLiabilityInfo(project?: Project | null): LiabilityInfo {
    const months = project?.liabilityPeriodMonths
      ?? (project?.liabilityPeriodYears ? Math.round(Number(project.liabilityPeriodYears) * 12) : null);
    return calculateLiabilityInfo(this.getDlpBaseDate(project), months, project?.dlpCalculatedFrom);
  }

  getProjectTenderAmount(project?: Project | null): number {
    return Number(project?.finalContractAmount || project?.tenderedCost || project?.estimatedTenderCost || 0);
  }

  getProjectAdditionalAmount(project?: Project | null): number {
    if (!project?.approvals || project.approvals.length === 0) return 0;
    return project.approvals.reduce((sum, a) => sum + (Number(a.amount) || 0), 0);
  }

  getProjectTotalEstAmount(project?: Project | null): number {
    return this.getProjectTenderAmount(project) + this.getProjectAdditionalAmount(project);
  }

  openAddApprovalForm() {
    this.editingApprovalId = null;
    this.approvalForm = {
      approvalType: 'Additional Amount',
      approvalNumber: '',
      approvalDate: '',
      amount: undefined,
      timeLimitExtensionDate: '',
      description: '',
      status: 'Approved'
    };
    this.showApprovalForm = true;
  }

  openEditApprovalForm(app: Approval) {
    this.editingApprovalId = app.id || null;
    this.approvalForm = { ...app };
    this.showApprovalForm = true;
  }

  cancelApprovalForm() {
    this.showApprovalForm = false;
    this.editingApprovalId = null;
  }

  saveApprovalEntry() {
    if (!this.selectedProject?.id) return;
    this.isSavingApproval = true;
    const req$ = this.editingApprovalId
      ? this.projectService.updateApproval(this.editingApprovalId, this.approvalForm)
      : this.projectService.createApproval(this.selectedProject.id, this.approvalForm);
    req$.subscribe({
      next: res => {
        if (this.selectedProject) {
          this.selectedProject.approvals = res.approvals || [];
        }
        this.showApprovalForm = false;
        this.editingApprovalId = null;
        this.isSavingApproval = false;
      },
      error: () => {
        this.isSavingApproval = false;
      }
    });
  }

  async deleteApprovalEntry(app: Approval) {
    if (!app.id || !this.selectedProject?.id) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: 'Delete this approval / additional amount entry?',
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!confirmed) return;
    this.projectService.deleteApproval(app.id).subscribe({
      next: res => {
        if (this.selectedProject) {
          this.selectedProject.approvals = res.approvals || [];
        }
      }
    });
  }

  saveProject() {
    this.recalculateProjectDatesLocally(this.projectData);
    this.updateProjectTimeLimitSummary();
    if (!this.validateTenderHeaderBeforeSave()) {
      return;
    }
    if (this.projectData.sdReleased && !this.projectData.sdReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.SD_RELEASE_DATE_REQUIRED_MSG);
      return;
    }
    if (this.projectData.emdConvertedToSd && !this.projectData.emdConversionDate) {
      this.toastService.error('Conversion Date is required when EMD is converted into Security Deposit.');
      return;
    }
    this.syncNegotiationPreview();
    if (this.projectData.sdRefNo) {
      this.projectData.sdFdrNo = this.projectData.sdRefNo;
    }
    if (this.projectData.rmFirstStatus === 'Received' && !this.projectData.rmFirstReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.RM_FIRST_RELEASE_DATE_REQUIRED_MSG);
      return;
    }
    if (this.projectData.rmLastStatus === 'Received' && !this.projectData.rmLastReleaseDate) {
      this.toastService.error(Constants.TENDERS_DEPOSITS.RM_LAST_RELEASE_DATE_REQUIRED_MSG);
      return;
    }
    this.projectData.departmentName = this.projectData.departmentName!.toString().trim();
    this.projectData.tenderId = this.projectData.tenderId!.toString().replace(/\D/g, '');
    if (this.projectData.noticeNo) {
      this.projectData.noticeNo = this.projectData.noticeNo.toUpperCase();
    }
    // Exclude read-only child collections (backend never modifies raBills/approvals on project save)
    const { raBills: _raBills, approvals: _approvals, ...payload } = this.projectData;
    if (this.mode === 'edit' && this.projectData.id) {
      this.projectService.updateProject(this.projectData.id, payload).subscribe({
        next: (res) => {
          this.saveSuccess = true;
          this.saveAttempted = false;
          this.loadProjects();
          setTimeout(() => {
            this.saveSuccess = false;
            this.mode = 'list';
          }, 1200);
        },
        error: () => {
          // Error toast is already displayed by KrsService with the server message
        }
      });
    } else {
      this.projectService.createProject(payload).subscribe({
        next: (res) => {
          this.saveSuccess = true;
          this.saveAttempted = false;
          this.loadProjects();
          setTimeout(() => {
            this.saveSuccess = false;
            this.mode = 'list';
          }, 1200);
        },
        error: () => {
          // Error toast is already displayed by KrsService with the server message
        }
      });
    }
  }
}
