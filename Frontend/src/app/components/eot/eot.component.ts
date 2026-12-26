import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { PermissionService } from '../../services/permission.service';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-eot',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './eot.component.html'
})
export class EotComponent {
  readonly permissionService = inject(PermissionService);
  readonly PAGE_KEY = Constants.PAGE_KEYS.TIME_EXTENSIONS;
  readonly ACTION = Constants.ACTION_KEYS;
}
