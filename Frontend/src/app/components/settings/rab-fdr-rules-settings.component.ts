import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { DepartmentRabFdrRule, RabFdrService } from '../../services/rab-fdr.service';
import { MasterDataService, DepartmentMaster } from '../../services/master-data.service';
import { PermissionService } from '../../services/permission.service';
import { ToastService } from '../../services/toast.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-rab-fdr-rules-settings',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <section class="card settings-card" style="margin-top: 20px;">
      <div class="card-hdr settings-card-hdr">
        <div>
          <h3>🧾 Department-wise RAB FDR Release Rules</h3>
          <p class="settings-card-sub">Configure default RAB FDR % and automatic Release Due Date calculation rule per department.</p>
        </div>
        <button *ngIf="canEdit" type="button" class="btn btn-primary" (click)="openNew()">+ Add Dept Rule</button>
      </div>
      <div class="card-body">
        <div *ngIf="showForm" style="padding: 14px; border-radius: 10px; border: 1px solid rgba(59,130,246,0.35); background: rgba(59,130,246,0.06); margin-bottom: 14px;">
          <div style="display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 10px;">
            <div class="form-group">
              <label for="rfRuleDept">Department *</label>
              <select id="rfRuleDept" [(ngModel)]="form.departmentId" (change)="onDeptSelect()">
                <option [ngValue]="null">Select department...</option>
                <option *ngFor="let d of departments" [ngValue]="d.id">{{ d.name }}</option>
              </select>
            </div>
            <div class="form-group">
              <label for="rfRuleName">Department Name *</label>
              <input id="rfRuleName" type="text" [(ngModel)]="form.departmentName" placeholder="Or type department name">
            </div>
            <div class="form-group">
              <label for="rfRulePct">Default FDR %</label>
              <input id="rfRulePct" type="number" step="0.1" min="0.1" max="100" [(ngModel)]="form.defaultFdrPercent">
            </div>
            <div class="form-group">
              <label for="rfRuleBasis">Calculate Release Due Date From</label>
              <select id="rfRuleBasis" [(ngModel)]="form.releaseBasis">
                <option *ngFor="let b of basisOptions" [value]="b.value">{{ b.label }}</option>
              </select>
            </div>
            <div class="form-group">
              <label for="rfRuleMonths">Add Months</label>
              <input id="rfRuleMonths" type="number" min="0" [(ngModel)]="form.releaseMonths">
            </div>
            <div class="form-group">
              <label for="rfRuleDays">Add Days</label>
              <input id="rfRuleDays" type="number" min="0" [(ngModel)]="form.releaseDays">
            </div>
          </div>
          <div class="form-group" style="margin-top: 10px;">
            <label for="rfRuleDesc">Rule Description (Shown with each RAB FDR)</label>
            <input id="rfRuleDesc" type="text" [(ngModel)]="form.ruleDescription" placeholder="e.g. Released 6 months after RA Bill submission">
          </div>
          <div style="display: flex; gap: 8px; justify-content: flex-end; margin-top: 10px;">
            <button type="button" class="btn btn-secondary" (click)="showForm = false">Cancel</button>
            <button type="button" class="btn btn-primary" (click)="saveRule()">Save Rule</button>
          </div>
        </div>

        <div class="table-responsive">
          <table style="width: 100%; border-collapse: collapse; font-size: 0.85rem;">
            <thead>
              <tr>
                <th style="text-align: left; padding: 8px; border-bottom: 1px solid var(--border);">Department</th>
                <th style="text-align: left; padding: 8px; border-bottom: 1px solid var(--border);">Default %</th>
                <th style="text-align: left; padding: 8px; border-bottom: 1px solid var(--border);">Release Basis</th>
                <th style="text-align: left; padding: 8px; border-bottom: 1px solid var(--border);">Offset</th>
                <th style="text-align: left; padding: 8px; border-bottom: 1px solid var(--border);">Rule Label</th>
                <th *ngIf="canEdit" style="text-align: right; padding: 8px; border-bottom: 1px solid var(--border);">Actions</th>
              </tr>
            </thead>
            <tbody>
              <tr *ngFor="let r of rules">
                <td style="padding: 8px; border-bottom: 1px solid var(--border);"><strong>{{ r.departmentName }}</strong></td>
                <td style="padding: 8px; border-bottom: 1px solid var(--border);">{{ r.defaultFdrPercent }}%</td>
                <td style="padding: 8px; border-bottom: 1px solid var(--border);">{{ r.releaseBasis }}</td>
                <td style="padding: 8px; border-bottom: 1px solid var(--border);">{{ r.releaseMonths || 0 }}m {{ r.releaseDays || 0 }}d</td>
                <td style="padding: 8px; border-bottom: 1px solid var(--border);">{{ r.ruleDescription || '—' }}</td>
                <td *ngIf="canEdit" style="padding: 8px; border-bottom: 1px solid var(--border); text-align: right;">
                  <button type="button" class="btn btn-secondary" style="padding: 3px 8px; font-size: 12px; margin-right: 4px;" (click)="editRule(r)">Edit</button>
                  <button type="button" class="btn btn-secondary" style="padding: 3px 8px; font-size: 12px; color: #ef4444;" (click)="deleteRule(r)">Delete</button>
                </td>
              </tr>
              <tr *ngIf="rules.length === 0">
                <td [attr.colspan]="canEdit ? 6 : 5" style="padding: 16px; text-align: center; opacity: 0.7;">
                  No department RAB FDR release rules configured yet.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </section>
  `
})
export class RabFdrRulesSettingsComponent implements OnInit {
  private readonly rabFdrService = inject(RabFdrService);
  private readonly masterDataService = inject(MasterDataService);
  private readonly permissionService = inject(PermissionService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);

  readonly basisOptions = Constants.TENDERS_DEPOSITS.RAB_FDR_RELEASE_BASIS_OPTIONS;
  rules: DepartmentRabFdrRule[] = [];
  departments: DepartmentMaster[] = [];
  showForm = false;
  form: DepartmentRabFdrRule = this.emptyForm();

  get canEdit(): boolean {
    return this.permissionService.can(Constants.PAGE_KEYS.SETTINGS, Constants.ACTION_KEYS.EDIT);
  }

  ngOnInit(): void {
    this.loadRules();
    this.masterDataService.getAllDepartmentMasters().subscribe({
      next: (depts: DepartmentMaster[]) => { this.departments = depts || []; },
      error: () => { this.departments = []; }
    });
  }

  loadRules(): void {
    this.rabFdrService.getRules().subscribe({
      next: list => { this.rules = list || []; },
      error: () => { this.rules = []; }
    });
  }

  openNew(): void {
    this.form = this.emptyForm();
    this.showForm = true;
  }

  editRule(r: DepartmentRabFdrRule): void {
    this.form = { ...r };
    this.showForm = true;
  }

  onDeptSelect(): void {
    const match = this.departments.find(d => d.id === this.form.departmentId);
    if (match) {
      this.form.departmentName = match.name;
    }
  }

  saveRule(): void {
    if (!this.form.departmentName?.trim()) {
      this.toastService.warning('Department name is required.');
      return;
    }
    this.rabFdrService.saveRule(this.form).subscribe({
      next: () => {
        this.toastService.success('Department RAB FDR release rule saved!');
        this.showForm = false;
        this.loadRules();
      },
      error: err => this.toastService.error(err?.error?.message || 'Failed to save rule.')
    });
  }

  async deleteRule(r: DepartmentRabFdrRule): Promise<void> {
    if (!r.id) return;
    const ok = await this.confirmDialog.confirm({
      title: 'Delete Department Rule',
      message: `Delete RAB FDR rule for ${r.departmentName}?`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!ok) return;
    this.rabFdrService.deleteRule(r.id).subscribe({
      next: () => {
        this.toastService.success('Rule deleted.');
        this.loadRules();
      },
      error: () => this.toastService.error('Failed to delete rule.')
    });
  }

  private emptyForm(): DepartmentRabFdrRule {
    return {
      departmentId: null,
      departmentName: '',
      defaultFdrPercent: 5,
      releaseBasis: 'SUBMISSION_DATE',
      releaseMonths: 0,
      releaseDays: 0,
      ruleDescription: ''
    };
  }
}
