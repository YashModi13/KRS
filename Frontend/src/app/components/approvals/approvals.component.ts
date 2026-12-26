import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IndianNumberDirective } from '../../directives/indian-number.directive';
import { PermissionService } from '../../services/permission.service';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-approvals',
  standalone: true,
  imports: [CommonModule, IndianNumberDirective],
  templateUrl: './approvals.component.html',
  styleUrl: './approvals.component.css'
})
export class ApprovalsComponent {
  readonly permissionService = inject(PermissionService);
  readonly PAGE_KEY = Constants.PAGE_KEYS.APPROVALS;
  readonly ACTION = Constants.ACTION_KEYS;

  get canCreate(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.CREATE);
  }
}
