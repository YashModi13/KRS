import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface TodoAssignableUser {
  id: number;
  username: string;
  email?: string;
}

export interface TodoGoalHistoryEntry {
  id: number;
  workflowId: string;
  taskId: number;
  stepOrder?: number;
  action: string;
  actorUserId?: number;
  actorUsername?: string;
  targetUserId?: number;
  targetUsername?: string;
  instructions?: string;
  note?: string;
  createdAt: string;
}

export interface TodoGoal {
  id?: number;
  taskDescription: string;
  priority: string;
  targetDate?: string;
  isDone?: boolean;
  doneNote?: string;
  isActive?: boolean;
  createdAt?: string;
  createdBy?: any;
  updatedAt?: string;
  updatedBy?: any;
  doneDate?: string;
  doneBy?: any;
  assignedTo?: any;
  assignedToUserId?: number | null;
  assignedBy?: any;
  taskStatus?: string;
  workflowId?: string;
  stepOrder?: number;
  parentTaskId?: number;
  isUnlocked?: boolean;
  instructions?: string;
  nextAssignedTo?: any;
  nextAssignedToUserId?: number | null;
  nextInstructions?: string;
  nextPriority?: string;
  nextTargetDate?: string;
  projectId?: number | null;
  overallWorkflowStatus?: string;
  currentWorkflowUser?: string;
  totalWorkflowSteps?: number;
}

export interface TodoWorkflowHistoryResponse {
  steps: TodoGoal[];
  history: TodoGoalHistoryEntry[];
}

@Injectable({
  providedIn: 'root'
})
export class TodoService {
  private readonly krsService = inject(KrsService);

  getActiveTodos(date?: string): Observable<TodoGoal[]> {
    const params: any = {};
    if (date) params.date = date;
    return this.krsService.get<TodoGoal[]>(RestUrl.TODOS, params);
  }

  getAssignableUsers(): Observable<TodoAssignableUser[]> {
    return this.krsService.get<TodoAssignableUser[]>(RestUrl.TODOS_ASSIGNABLE_USERS);
  }

  createTodo(todo: TodoGoal): Observable<TodoGoal> {
    return this.krsService.post<TodoGoal>(RestUrl.TODOS, todo);
  }

  updateTodo(id: number, todo: Partial<TodoGoal>): Observable<TodoGoal> {
    return this.krsService.put<TodoGoal>(`${RestUrl.TODOS}/${id}`, todo);
  }

  changeStatus(id: number, status: string, note?: string): Observable<TodoGoal> {
    return this.krsService.put<TodoGoal>(RestUrl.TODO_STATUS(id), { status, note });
  }

  toggleDone(id: number, doneNote?: string): Observable<TodoGoal> {
    return this.krsService.put<TodoGoal>(`${RestUrl.TODOS}/${id}/toggle-done`, { doneNote });
  }

  addNextTask(
    parentTaskId: number,
    payload: { nextAssignedToUserId: number; instructions: string; priority: string; targetDate?: string }
  ): Observable<TodoGoal> {
    return this.krsService.post<TodoGoal>(RestUrl.TODO_NEXT_TASK(parentTaskId), payload);
  }

  unlockStep(id: number): Observable<TodoGoal> {
    return this.krsService.put<TodoGoal>(RestUrl.TODO_UNLOCK(id), {});
  }

  getWorkflowHistory(workflowId: string): Observable<TodoWorkflowHistoryResponse> {
    return this.krsService.get<TodoWorkflowHistoryResponse>(RestUrl.TODO_WORKFLOW_HISTORY(workflowId));
  }

  deleteTodo(id: number): Observable<void> {
    return this.krsService.delete<void>(`${RestUrl.TODOS}/${id}`);
  }
}
