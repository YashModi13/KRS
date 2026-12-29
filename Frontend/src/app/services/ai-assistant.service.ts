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
  reply: string;
  provider: string;
  model: string;
  usedFallback: boolean;
  allowedModules: string[];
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

  chat(message: string, history: AiChatTurn[]): Observable<AiChatResponse> {
    return this.krsService.post<AiChatResponse>(RestUrl.AI.CHAT, { message, history }, null);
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
