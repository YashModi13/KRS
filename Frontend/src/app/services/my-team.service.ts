import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface TeamMemberNode {
  id: number;
  username: string;
  roles: string;
  online: boolean;
  lastSeenAt: string | null;
  directCount: number;
  totalDescendants: number;
  isSelf: boolean;
  children: TeamMemberNode[];
}

export interface MyTeamResponse {
  root: TeamMemberNode;
  totalReports: number;
  onlineReports: number;
  offlineReports: number;
}

@Injectable({ providedIn: 'root' })
export class MyTeamService {
  private readonly krsService = inject(KrsService);

  getMyTeam(): Observable<MyTeamResponse> {
    return this.krsService.get<MyTeamResponse>(RestUrl.USERS_MY_TEAM);
  }
}
