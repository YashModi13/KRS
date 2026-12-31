import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { ActivatedRoute, Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subject } from 'rxjs';
import { debounceTime } from 'rxjs/operators';
import { Project, ProjectService, RaBill } from '../../services/project.service';
import { RaBillGlobalSummary, RaBillProjectSummary, RaBillService } from '../../services/ra-bill.service';
import { ToastService } from '../../services/toast.service';
import { PermissionService } from '../../services/permission.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { Constants } from '../../utils/constant';
import { RaBillChecklistModalComponent } from '../shared/ra-bill-checklist-modal/ra-bill-checklist-modal.component';
import { RabFdrPanelComponent } from '../shared/rab-fdr-panel/rab-fdr-panel.component';

@Component({
  selector: 'app-ra-bills',
  standalone: true,
  imports: [CommonModule, FormsModule, RaBillChecklistModalComponent, RabFdrPanelComponent],
  templateUrl: './ra-bills.component.html',
  styleUrl: './ra-bills.component.css'
})
export class RaBillsComponent implements OnInit, OnDestroy {
  private readonly raBillService = inject(RaBillService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly realtimeService = inject(RealtimeService);
  private queryParamSub?: Subscription;
  private wsSub?: Subscription;
  private readonly projectService = inject(ProjectService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  readonly permissionService = inject(PermissionService);
  readonly PAGE_KEY = Constants.PAGE_KEYS.RA_BILLS;
  readonly ICONS = Constants.ICONS;
  readonly ACTION = Constants.ACTION_KEYS;

  viewMode: 'projects' | 'bills' = 'projects';

  // Active Projects summary state
  projectRows: RaBillProjectSummary[] = [];
  totalProjectRows = 0;
  projectScope: 'active' | 'billed' | 'unbilled' | 'all' = 'active';
  projectSearch = '';
  projectLimit = 10;
  projectOffset = 0;
  isLoadingProjects = false;

  // Global KPI summary
  globalSummary: RaBillGlobalSummary = {
    activeProjects: 0,
    projectsBilled: 0,
    totalBills: 0,
    totalGrossBilled: 0,
    totalNetPayment: 0,
    totalWithheldBalance: 0
  };

  get displayedKpiSummary(): RaBillGlobalSummary {
    if (this.viewMode === 'bills') {
      return {
        activeProjects: this.globalSummary.activeProjects,
        projectsBilled: this.globalSummary.allProjectsBilled ?? this.globalSummary.projectsBilled,
        totalBills: this.globalSummary.allBillsCount ?? this.globalSummary.totalBills,
        totalGrossBilled: this.globalSummary.allGrossBilled ?? this.globalSummary.totalGrossBilled,
        totalNetPayment: this.globalSummary.allNetPayment ?? this.globalSummary.totalNetPayment,
        totalWithheldBalance: this.globalSummary.allWithheldBalance ?? this.globalSummary.totalWithheldBalance
      };
    }
    return this.globalSummary;
  }

  // Expanded inline bill rows per project
  expandedProjectId: number | null = null;
  expandedBills: RaBill[] = [];
  isLoadingExpandedBills = false;

  // All Submitted Bills tab state
  raBills: RaBill[] = [];
  projects: Project[] = [];
  pickerProjects: Project[] = [];
  isLoading = false;
  isLoadingPicker = false;
  selectedProjectId: number | null = null;
  searchQuery = '';
  statusFilter = '';

  // Pre-Audit Checklist Modal state
  showModal = false;
  modalMode: 'create' | 'edit' | 'view' = 'create';
  modalProject: Project | null = null;
  modalBill: RaBill | null = null;
  modalProjectBills: RaBill[] = [];

  // Searchable Project Picker state
  showProjectPicker = false;
  pickerProjectId: number | null = null;
  pickerSelectedProject: Project | null = null;
  pickerSearch = '';
  pickerTotalMatches = 0;

  private readonly projectSearchSubject = new Subject<string>();
  private readonly pickerSearchSubject = new Subject<string>();

  ngOnInit(): void {
    this.projectSearchSubject.pipe(debounceTime(350)).subscribe(() => {
      this.projectOffset = 0;
      this.loadActiveProjects();
    });
    this.pickerSearchSubject.pipe(debounceTime(300)).subscribe(query => {
      this.fetchPickerProjects(query);
    });
    this.loadActiveProjects();
    this.loadProjects();

    this.queryParamSub = this.route.queryParams.subscribe(params => {
      const billId = Number(params['billId']);
      const projectId = Number(params['projectId']);
      if (billId > 0) {
        this.raBillService.getById(billId).subscribe({
          next: bill => {
            if (bill) {
              this.switchViewMode('bills');
              this.openBillModal(bill, this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT) ? 'edit' : 'view');
            }
          }
        });
        this.router.navigate([], { queryParams: { billId: null }, queryParamsHandling: 'merge', replaceUrl: true });
      } else if (projectId > 0) {
        this.selectedProjectId = projectId;
        this.switchViewMode('bills');
        this.router.navigate([], { queryParams: { projectId: null }, queryParamsHandling: 'merge', replaceUrl: true });
      }
    });

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.RA_BILLS, T.PROJECTS, T.APPROVALS, T.SETTINGS],
      () => {
        this.loadActiveProjects();
        this.loadProjects();
        if (this.viewMode === 'bills') {
          this.loadBills();
        }
        if (this.expandedProjectId) {
          this.raBillService.getByProject(this.expandedProjectId).subscribe({
            next: (rows: RaBill[]) => { this.expandedBills = rows || []; }
          });
        }
      },
      this.PAGE_KEY
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.queryParamSub?.unsubscribe();
  }

  switchViewMode(mode: 'projects' | 'bills'): void {
    this.viewMode = mode;
    if (mode === 'projects') {
      this.loadActiveProjects();
    } else {
      this.loadBills();
    }
  }

  loadActiveProjects(): void {
    this.isLoadingProjects = true;
    this.raBillService.getActiveProjectsWithBills({
      scope: this.projectScope,
      search: this.projectSearch,
      limit: this.projectLimit,
      offset: this.projectOffset
    }).subscribe({
      next: (res) => {
        this.projectRows = res.data || [];
        this.totalProjectRows = res.total || 0;
        if (res.summary) {
          this.globalSummary = res.summary;
        }
        this.isLoadingProjects = false;
      },
      error: () => {
        this.isLoadingProjects = false;
        this.toastService.error('Failed to load active projects');
      }
    });
  }

  onProjectSearchInput(): void {
    this.projectSearchSubject.next(this.projectSearch);
  }

  clearProjectSearch(): void {
    this.projectSearch = '';
    this.projectOffset = 0;
    this.loadActiveProjects();
  }

  onProjectScopeChange(): void {
    this.projectOffset = 0;
    this.expandedProjectId = null;
    this.expandedBills = [];
    this.loadActiveProjects();
  }

  onProjectLimitChange(): void {
    this.projectOffset = 0;
    this.loadActiveProjects();
  }

  prevProjectPage(): void {
    if (this.projectOffset >= this.projectLimit) {
      this.projectOffset -= this.projectLimit;
      this.loadActiveProjects();
    }
  }

  nextProjectPage(): void {
    if (this.projectOffset + this.projectLimit < this.totalProjectRows) {
      this.projectOffset += this.projectLimit;
      this.loadActiveProjects();
    }
  }

  goToProjectPage(page: number): void {
    if (page < 1 || page > this.projectTotalPages || page === this.projectCurrentPage) {
      return;
    }
    this.projectOffset = (page - 1) * this.projectLimit;
    this.expandedProjectId = null;
    this.expandedBills = [];
    this.loadActiveProjects();
  }

  get projectCurrentPage(): number {
    return Math.floor(this.projectOffset / this.projectLimit) + 1;
  }

  get projectTotalPages(): number {
    return Math.max(1, Math.ceil(this.totalProjectRows / this.projectLimit));
  }

  get visibleProjectPages(): number[] {
    const total = this.projectTotalPages;
    const current = this.projectCurrentPage;
    const maxButtons = 5;
    if (total <= maxButtons) {
      return Array.from({ length: total }, (_, idx) => idx + 1);
    }
    let start = Math.max(1, current - 2);
    let end = Math.min(total, start + maxButtons - 1);
    if (end - start + 1 < maxButtons) {
      start = Math.max(1, end - maxButtons + 1);
    }
    const pages: number[] = [];
    for (let i = start; i <= end; i++) {
      pages.push(i);
    }
    return pages;
  }

  get projectShowingText(): string {
    if (this.totalProjectRows === 0) return 'Showing 0 of 0 projects';
    const start = this.projectOffset + 1;
    const end = Math.min(this.projectOffset + this.projectLimit, this.totalProjectRows);
    return `Showing ${start}–${end} of ${this.totalProjectRows} projects`;
  }

  get isProjectPrevDisabled(): boolean {
    return this.projectOffset <= 0;
  }

  get isProjectNextDisabled(): boolean {
    return this.projectOffset + this.projectLimit >= this.totalProjectRows;
  }

  toggleExpandProject(row: RaBillProjectSummary): void {
    if (this.expandedProjectId === row.projectId) {
      this.expandedProjectId = null;
      this.expandedBills = [];
      return;
    }
    this.expandedProjectId = row.projectId;
    this.loadExpandedBills(row.projectId);
  }

  private loadExpandedBills(projectId: number): void {
    this.isLoadingExpandedBills = true;
    this.raBillService.getByProject(projectId).subscribe({
      next: (bills) => {
        if (this.expandedProjectId === projectId) {
          this.expandedBills = bills || [];
        }
        this.isLoadingExpandedBills = false;
      },
      error: () => {
        this.expandedBills = [];
        this.isLoadingExpandedBills = false;
      }
    });
  }

  loadProjects(): void {
    this.projectService.getAllProjects(200, 0).subscribe({
      next: (res) => {
        this.projects = res.data || [];
      },
      error: () => {
        this.projects = [];
      }
    });
  }

  loadBills(): void {
    this.isLoading = true;
    this.raBillService.getAllRaBills({
      projectId: this.selectedProjectId,
      status: this.statusFilter,
      search: this.searchQuery
    }).subscribe({
      next: (bills) => {
        this.raBills = bills || [];
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
        this.toastService.error('Failed to load RA bills');
      }
    });
  }

  clearSearch(): void {
    this.searchQuery = '';
    this.loadBills();
  }

  getBillDeductions(bill: RaBill): number {
    return (Number(bill.rm5Percent) || 0)
      + (Number(bill.tds2Percent) || 0)
      + (Number(bill.labourCess1Percent) || 0)
      + (Number(bill.cgst1Percent) || 0)
      + (Number(bill.sgst1Percent) || 0)
      + (Number(bill.withheldAmount) || 0)
      + (Number(bill.liquidityDamage) || 0);
  }

  sumBillsField(bills: RaBill[], field: 'grossBillAmount' | 'totalGst' | 'netPayment'): number {
    return (bills || []).reduce((sum, b) => sum + (Number(b[field]) || 0), 0);
  }

  sumBillsDeductions(bills: RaBill[]): number {
    return (bills || []).reduce((sum, b) => sum + this.getBillDeductions(b), 0);
  }

  getProjectLabel(bill: RaBill): string {
    const p = bill.project;
    if (!p) return bill.nameOfWorkSnapshot || 'Project';
    return p.noticeNo || p.packageNo || p.nameOfWork || `Tender #${p.tenderId}`;
  }

  getSummaryRowTitle(row: RaBillProjectSummary): string {
    return row.noticeNo || row.packageNo || row.nameOfWork || `Tender #${row.tenderId}`;
  }

  onAddNewBillClick(): void {
    if (this.viewMode === 'bills' && this.selectedProjectId) {
      this.openCreateModalForProject(this.selectedProjectId);
      return;
    }
    this.pickerSearch = '';
    this.pickerProjectId = null;
    this.pickerSelectedProject = null;
    this.showProjectPicker = true;
    this.fetchPickerProjects('');
  }

  onPickerSearchChange(): void {
    this.pickerSearchSubject.next(this.pickerSearch);
  }

  private fetchPickerProjects(query: string): void {
    const q = (query || '').trim();
    const isNumericOnly = /^\d+$/.test(q);
    const filters: Record<string, string> = {};
    if (q) {
      if (isNumericOnly) {
        filters['tenderId'] = q;
      } else {
        filters['nameOfWork'] = q;
      }
    }

    this.isLoadingPicker = true;
    this.projectService.getAllProjects(25, 0, undefined, undefined, filters).subscribe({
      next: (res) => {
        const list = res.data || [];
        const total = res.total || list.length;

        if (q && !isNumericOnly && list.length === 0) {
          this.projectService.getAllProjects(25, 0, undefined, undefined, { noticeNo: q }).subscribe({
            next: (noticeRes) => {
              this.pickerProjects = noticeRes.data || [];
              this.pickerTotalMatches = noticeRes.total || this.pickerProjects.length;
              this.isLoadingPicker = false;
            },
            error: () => {
              this.pickerProjects = [];
              this.pickerTotalMatches = 0;
              this.isLoadingPicker = false;
            }
          });
          return;
        }

        this.pickerProjects = list;
        this.pickerTotalMatches = total;
        this.isLoadingPicker = false;
      },
      error: () => {
        this.pickerProjects = [];
        this.pickerTotalMatches = 0;
        this.isLoadingPicker = false;
      }
    });
  }

  selectPickerProject(project: Project): void {
    this.pickerProjectId = project.id ?? null;
    this.pickerSelectedProject = project;
  }

  chooseAndOpenProject(project: Project): void {
    if (!project.id) return;
    this.showProjectPicker = false;
    this.openCreateModalForProject(project.id);
  }

  closeProjectPicker(): void {
    this.showProjectPicker = false;
  }

  confirmProjectPicker(): void {
    if (!this.pickerProjectId) {
      this.toastService.warning('Please select a project first.');
      return;
    }
    const id = Number(this.pickerProjectId);
    this.showProjectPicker = false;
    this.openCreateModalForProject(id);
  }

  openCreateModalForProject(projectId: number): void {
    this.raBillService.getByProject(projectId).subscribe({
      next: (existingBills) => {
        this.modalProjectBills = existingBills || [];
        this.raBillService.getNextTemplate(projectId).subscribe({
          next: (template) => {
            this.modalProject = template.project
              || this.pickerSelectedProject
              || this.projects.find(p => p.id === projectId)
              || null;
            this.modalBill = template;
            this.modalMode = 'create';
            this.showModal = true;
          },
          error: () => this.toastService.error('Failed to prepare RA bill form')
        });
      },
      error: () => this.toastService.error('Failed to load project bills')
    });
  }

  openBillModal(bill: RaBill, mode: 'view' | 'edit', fallbackProjectId?: number): void {
    const projectId = bill.project?.id || fallbackProjectId;
    if (!projectId) {
      this.modalProject = null;
      this.modalProjectBills = [];
      this.modalBill = bill;
      this.modalMode = mode;
      this.showModal = true;
      return;
    }
    this.raBillService.getByProject(projectId).subscribe({
      next: (existingBills) => {
        this.modalProjectBills = existingBills || [];
        this.modalProject = bill.project || this.projects.find(p => p.id === projectId) || null;
        this.modalBill = bill;
        this.modalMode = mode;
        this.showModal = true;
      },
      error: () => {
        this.modalProjectBills = [];
        this.modalProject = bill.project || null;
        this.modalBill = bill;
        this.modalMode = mode;
        this.showModal = true;
      }
    });
  }

  onModalClosed(): void {
    this.showModal = false;
    this.modalBill = null;
  }

  onModalSaved(): void {
    this.showModal = false;
    this.modalBill = null;
    this.refreshAfterChange();
  }

  async deleteBill(bill: RaBill): Promise<void> {
    if (!bill.id) return;
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: `Delete ${bill.raBillNumber || 'this RA Bill'}? Cumulative totals for later bills will recalculate automatically.`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.raBillService.deleteBill(bill.id).subscribe({
      next: () => this.refreshAfterChange(),
      error: () => {
        // Error toast already shown by KrsService
      }
    });
  }

  viewBillCopy(bill: RaBill): void {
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

  onInlineFileUpload(bill: RaBill, event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file || !bill.id) return;
    if (file.size > Constants.FILE_UPLOAD.MAX_SIZE_BYTES) {
      this.toastService.error(Constants.FILE_UPLOAD.TOO_LARGE_MSG);
      return;
    }
    this.raBillService.uploadBillCopy(bill.id, file).subscribe({
      next: () => this.refreshAfterChange(),
      error: () => {
        // Error toast already shown by KrsService
      }
    });
  }

  private refreshAfterChange(): void {
    this.loadActiveProjects();
    if (this.expandedProjectId) {
      this.loadExpandedBills(this.expandedProjectId);
    }
    if (this.viewMode === 'bills') {
      this.loadBills();
    }
  }
}
