import { Component } from '@angular/core';
import { IndianNumberDirective } from '../../directives/indian-number.directive';

@Component({
  selector: 'app-approvals',
  standalone: true,
  imports: [IndianNumberDirective],
  templateUrl: './approvals.component.html',
  styleUrl: './approvals.component.css'
})
export class ApprovalsComponent {}
