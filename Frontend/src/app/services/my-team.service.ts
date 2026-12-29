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
  notifStatus?: 'ALL' | 'FILTERED' | 'MUTED' | string | null;
  children: TeamMemberNode[];
}

export interface MyTeamResponse {
  root: TeamMemberNode;
  totalReports: number;
  onlineReports: number;
  offlineReports: number;
}

export interface TeamNotifPagePref {
  pageKey: string;
  label: string;
  icon: string;
  allowCreate: boolean;
  allowUpdate: boolean;
  allowDelete: boolean;
}

export interface TeamMemberNotifPrefs {
  memberUserId: number;
  muteAll: boolean;
  status: 'ALL' | 'FILTERED' | 'MUTED' | string;
  pages: TeamNotifPagePref[];
}

export interface SaveTeamNotifPrefsPayload {
  muteAll: boolean;
  disabledRules: Array<{ pageKey: string; actionType: 'CREATE' | 'UPDATE' | 'DELETE' | 'ALL' }>;
}

@Injectable({ providedIn: 'root' })
export class MyTeamService {
  private readonly krsService = inject(KrsService);

  getMyTeam(): Observable<MyTeamResponse> {
    return this.krsService.get<MyTeamResponse>(RestUrl.USERS_MY_TEAM);
  }

  getMemberPrefs(memberId: number): Observable<TeamMemberNotifPrefs> {
    return this.krsService.get<TeamMemberNotifPrefs>(RestUrl.USERS_MY_TEAM_NOTIF_PREFS(memberId));
  }

  saveMemberPrefs(memberId: number, payload: SaveTeamNotifPrefsPayload): Observable<TeamMemberNotifPrefs> {
    return this.krsService.put<TeamMemberNotifPrefs>(
      RestUrl.USERS_MY_TEAM_NOTIF_PREFS(memberId),
      payload,
      'Notification preferences saved!'
    );
  }
}
