import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';

export interface AiStatus {
  enabled: boolean;
  assistantName: string;
  provider: string;
  modelName: string;
  externalKeyConfigured: boolean;
  allowedModules: string[];
}

export interface AiSettings {
  enabled: boolean;
  assistantName: string;
  provider: string;
  effectiveProvider?: string;
  modelName: string;
  customBaseUrl?: string;
  apiKeyConfigured?: boolean;
  apiKeySource?: 'ENV' | 'DB' | 'NONE';
  detectedProvider?: string;
  apiKey?: string;
  clearApiKey?: boolean;
  maxTokens: number;
  temperature: number;
  fallbackToBuiltin: boolean;
  systemPrompt: string;
  updatedBy?: string | null;
  updatedAt?: string | null;
}

export interface AiModelsResponse {
  provider: string;
  models: string[];
  defaultModel?: string;
}

export interface AiChatTurn {
  role: 'user' | 'assistant';
  content: string;
}

export interface AiChatResponse {
  sessionId?: number;
  sessionTitle?: string;
  reply: string;
  provider: string;
  model: string;
  usedFallback: boolean;
  allowedModules: string[];
  timeZone?: string;
  timeZoneLabel?: string;
  timestamp?: string;
}

export interface AiChatSession {
  id: number;
  title: string;
  messageCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface AiChatHistoryMessage {
  id: number;
  role: 'user' | 'assistant';
  content: string;
  provider?: string;
  model?: string;
  usedFallback?: boolean;
  timestamp?: string;
}

export interface AiTestResponse {
  success: boolean;
  provider: string;
  model: string;
  latencyMs: number;
  replyPreview?: string;
  message: string;
}

@Injectable({
  providedIn: 'root'
})
export class AiAssistantService {
  private readonly krsService = inject(KrsService);

  getStatus(): Observable<AiStatus> {
    return this.krsService.get<AiStatus>(RestUrl.AI.STATUS);
  }

  chat(message: string, history: AiChatTurn[], sessionId?: number | null): Observable<AiChatResponse> {
    const timeZone = this.detectBrowserTimeZone();
    const body: Record<string, unknown> = { message, history, timeZone };
    if (sessionId) {
      body['sessionId'] = sessionId;
    }
    return this.krsService.post<AiChatResponse>(RestUrl.AI.CHAT, body, null);
  }

  detectBrowserTimeZone(): string {
    try {
      return Intl.DateTimeFormat().resolvedOptions().timeZone || '';
    } catch {
      // Fallback when browser Intl API is unavailable
      return '';
    }
  }

  getSessions(): Observable<AiChatSession[]> {
    return this.krsService.get<AiChatSession[]>(RestUrl.AI.SESSIONS);
  }

  getSessionMessages(sessionId: number): Observable<AiChatHistoryMessage[]> {
    return this.krsService.get<AiChatHistoryMessage[]>(RestUrl.AI.SESSION_MESSAGES(sessionId));
  }

  deleteSession(sessionId: number): Observable<{ deleted: boolean }> {
    return this.krsService.delete<{ deleted: boolean }>(RestUrl.AI.SESSION_DETAIL(sessionId), 'Chat deleted');
  }

  deleteAllSessions(): Observable<{ deleted: boolean }> {
    return this.krsService.delete<{ deleted: boolean }>(RestUrl.AI.SESSIONS, 'All chat history cleared');
  }

  getSettings(): Observable<AiSettings> {
    return this.krsService.get<AiSettings>(RestUrl.AI.SETTINGS);
  }

  updateSettings(payload: Partial<AiSettings>): Observable<{ settings: AiSettings; message: string }> {
    return this.krsService.put<{ settings: AiSettings; message: string }>(
      RestUrl.AI.SETTINGS,
      payload,
      Constants.AI.SAVED_MSG
    );
  }

  testConnection(payload?: Partial<AiSettings>): Observable<AiTestResponse> {
    return this.krsService.post<AiTestResponse>(RestUrl.AI.TEST, payload || {}, null);
  }

  listModels(payload?: Partial<AiSettings>): Observable<AiModelsResponse> {
    return this.krsService.post<AiModelsResponse>(RestUrl.AI.MODELS, payload || {}, null);
  }
}
