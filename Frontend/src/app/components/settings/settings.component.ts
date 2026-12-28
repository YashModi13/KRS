import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RaBillRateSettings } from '../../services/project.service';
import { RaBillService } from '../../services/ra-bill.service';
import { ToastService } from '../../services/toast.service';
import { PermissionService } from '../../services/permission.service';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-settings',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './settings.component.html'
})
export class SettingsComponent implements OnInit, OnDestroy {
  private readonly raBillService = inject(RaBillService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);
  readonly PAGE_KEY = Constants.PAGE_KEYS.SETTINGS;
  readonly ACTION = Constants.ACTION_KEYS;

  rates: RaBillRateSettings = {
    cgstRate: 9,
    sgstRate: 9,
    rmRate: 5,
    tdsRate: 2,
    labourCessRate: 1,
    cgstTdsRate: 1,
    sgstTdsRate: 1
  };
  isLoadingRates = false;
  isSavingRates = false;

  ngOnInit(): void {
    this.loadDefaultRates();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.SETTINGS], () => {
      this.loadDefaultRates();
    }, this.PAGE_KEY);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  loadDefaultRates(): void {
    this.isLoadingRates = true;
    this.raBillService.getDefaultRates().subscribe({
      next: (res) => {
        if (res) {
          this.rates = {
            cgstRate: Number(res.cgstRate ?? 9),
            sgstRate: Number(res.sgstRate ?? 9),
            rmRate: Number(res.rmRate ?? 5),
            tdsRate: Number(res.tdsRate ?? 2),
            labourCessRate: Number(res.labourCessRate ?? 1),
            cgstTdsRate: Number(res.cgstTdsRate ?? 1),
            sgstTdsRate: Number(res.sgstTdsRate ?? 1)
          };
        }
        this.isLoadingRates = false;
      },
      error: () => {
        this.isLoadingRates = false;
      }
    });
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  get totalGstRate(): number {
    return (Number(this.rates.cgstRate) || 0) + (Number(this.rates.sgstRate) || 0);
  }

  saveDefaultRates(): void {
    this.isSavingRates = true;
    this.raBillService.updateDefaultRates(this.rates).subscribe({
      next: (saved) => {
        this.rates = { ...saved };
        this.isSavingRates = false;
      },
      error: () => {
        this.isSavingRates = false;
        this.toastService.error('Failed to update default RA Bill rates');
      }
    });
  }

  resetStandardRates(): void {
    this.rates = {
      cgstRate: 9,
      sgstRate: 9,
      rmRate: 5,
      tdsRate: 2,
      labourCessRate: 1,
      cgstTdsRate: 1,
      sgstTdsRate: 1
    };
  }
}
