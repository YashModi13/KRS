import { Component, ElementRef, EventEmitter, HostListener, Input, OnChanges, Output, SimpleChanges, ViewChild, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AiAssistantService, AiChatSession, AiChatTurn, AiStatus } from '../../../services/ai-assistant.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { ToastService } from '../../../services/toast.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { Constants } from '../../../utils/constant';

interface InlinePart {
  text: string;
  bold: boolean;
  code: boolean;
  italic: boolean;
}

interface ContentBlock {
  type: 'heading' | 'paragraph' | 'bullet' | 'table' | 'spacer';
  text?: string;
  headers?: string[];
  rows?: string[][];
}

interface ChatMessageItem {
  id?: number;
  role: 'user' | 'assistant';
  content: string;
  blocks: ContentBlock[];
  provider?: string;
  model?: string;
  usedFallback?: boolean;
  timeZoneLabel?: string;
  timestamp: Date | string;
}

interface StarterCard {
  icon: string;
  title: string;
  desc: string;
  prompt: string;
  modules: string[];
}

@Component({
  selector: 'app-ai-chat-drawer',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe],
  templateUrl: './ai-chat-drawer.component.html',
  styleUrl: './ai-chat-drawer.component.css'
})
export class AiChatDrawerComponent implements OnChanges {
  private readonly aiService = inject(AiAssistantService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toastService = inject(ToastService);

  @Input() isOpen = false;
  @Input() aiStatus: AiStatus | null = null;
  @Output() closed = new EventEmitter<void>();

  @ViewChild('messagesContainer') messagesContainer?: ElementRef<HTMLDivElement>;
  @ViewChild('chatInput') chatInput?: ElementRef<HTMLTextAreaElement>;

  readonly quickPrompts = Constants.AI.QUICK_PROMPTS;
  readonly allStarterCards: StarterCard[] = Constants.AI.STARTER_CARDS;
  readonly pageLabels = Constants.RBAC.PAGE_LABELS;
  readonly browserTimeZone: string = this.aiService.detectBrowserTimeZone() || 'Local Time';

  activeView: 'chat' | 'history' = 'chat';
  isExpanded = false;
  showModules = false;

  currentSessionId: number | null = null;
  currentSessionTitle = '';
  sessions: AiChatSession[] = [];
  historySearch = '';
  isLoadingSessions = false;
  isLoadingSessionMessages = false;

  messages: ChatMessageItem[] = [];
  inputText = '';
  isSending = false;
  copiedIndex: number | null = null;
  copiedFullChat = false;

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['isOpen']?.currentValue) {
      if (this.messages.length === 0) {
        this.seedWelcomeMessage();
      }
      this.loadSessions(false);
      setTimeout(() => this.chatInput?.nativeElement?.focus(), 140);
      this.scrollToBottom();
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    if (this.isOpen) {
      this.close();
    }
  }

  get assistantTitle(): string {
    return this.aiStatus?.assistantName || Constants.AI.DEFAULT_NAME;
  }

  get activeProviderLabel(): string {
    const p = (this.aiStatus?.provider || 'BUILT_IN').toUpperCase();
    if (p === 'GROQ') return 'Groq AI';
    if (p === 'GEMINI') return 'Gemini AI';
    if (p === 'OPENROUTER') return 'OpenRouter AI';
    if (p === 'OPENAI') return 'OpenAI';
    if (p === 'ANTHROPIC') return 'Claude AI';
    if (p === 'XAI') return 'xAI Grok';
    if (p === 'CUSTOM') return 'Custom AI';
    return 'Live DB Engine';
  }

  get allowedModuleKeys(): string[] {
    return this.aiStatus?.allowedModules || [];
  }

  get allowedModuleNames(): string[] {
    return this.allowedModuleKeys.map(k => this.pageLabels[k] || k);
  }

  get visibleStarterCards(): StarterCard[] {
    const allowed = new Set(this.allowedModuleKeys);
    if (allowed.size === 0) {
      return [];
    }
    return this.allStarterCards.filter(card =>
      card.modules.length === 0 || card.modules.some(m => allowed.has(m))
    );
  }

  get showStarterHero(): boolean {
    return this.messages.length <= 1 && !this.isLoadingSessionMessages && !this.isSending;
  }

  get filteredSessions(): AiChatSession[] {
    const term = this.historySearch.trim().toLowerCase();
    if (!term) {
      return this.sessions;
    }
    return this.sessions.filter(s => (s.title || '').toLowerCase().includes(term));
  }

  switchView(view: 'chat' | 'history'): void {
    this.activeView = view;
    if (view === 'history') {
      this.loadSessions(true);
    } else {
      setTimeout(() => this.chatInput?.nativeElement?.focus(), 60);
    }
  }

  toggleExpand(): void {
    this.isExpanded = !this.isExpanded;
  }

  loadSessions(showSpinner: boolean): void {
    if (showSpinner) {
      this.isLoadingSessions = true;
    }
    this.aiService.getSessions().subscribe({
      next: list => {
        this.sessions = list || [];
        this.isLoadingSessions = false;
      },
      error: () => {
        this.isLoadingSessions = false;
      }
    });
  }

  openSession(session: AiChatSession): void {
    this.isLoadingSessionMessages = true;
    this.activeView = 'chat';
    this.currentSessionId = session.id;
    this.currentSessionTitle = session.title;
    this.aiService.getSessionMessages(session.id).subscribe({
      next: rows => {
        this.isLoadingSessionMessages = false;
        this.messages = (rows || []).map(m => ({
          id: m.id,
          role: m.role === 'user' ? 'user' : 'assistant',
          content: m.content,
          blocks: this.parseMarkdownBlocks(m.content),
          provider: m.provider,
          model: m.model,
          usedFallback: m.usedFallback,
          timestamp: m.timestamp || new Date()
        }));
        this.scrollToBottom();
      },
      error: () => {
        this.isLoadingSessionMessages = false;
        this.toastService.error('Could not load saved conversation.');
      }
    });
  }

  async deleteSession(session: AiChatSession, event: Event): Promise<void> {
    event.stopPropagation();
    const ok = await this.confirmDialog.confirm({
      title: 'Delete Chat History',
      message: `Delete "${session.title}"? This cannot be undone.`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (!ok) {
      return;
    }
    this.aiService.deleteSession(session.id).subscribe({
      next: () => {
        this.sessions = this.sessions.filter(s => s.id !== session.id);
        if (this.currentSessionId === session.id) {
          this.startNewChat();
        }
      }
    });
  }

  async clearAllHistory(): Promise<void> {
    if (this.sessions.length === 0) {
      return;
    }
    const ok = await this.confirmDialog.confirm({
      title: 'Clear All AI History',
      message: `Permanently delete all ${this.sessions.length} saved conversation(s)?`,
      confirmText: 'Clear All',
      variant: 'danger'
    });
    if (!ok) {
      return;
    }
    this.aiService.deleteAllSessions().subscribe({
      next: () => {
        this.sessions = [];
        this.startNewChat();
      }
    });
  }

  startNewChat(): void {
    this.currentSessionId = null;
    this.currentSessionTitle = '';
    this.activeView = 'chat';
    this.messages = [];
    this.seedWelcomeMessage();
    setTimeout(() => this.chatInput?.nativeElement?.focus(), 60);
    this.scrollToBottom();
  }

  private seedWelcomeMessage(): void {
    const count = this.allowedModuleNames.length;
    const scopeLine = count > 0
      ? `Trained on your live **KRS Construction** tables across **${count} permitted module(s)**.`
      : 'You currently do not have VIEW access to any modules.';
    const content = `Hello! I'm **${this.assistantTitle}**. ${scopeLine} All dates, deadlines, and timestamps use your system timezone (\`${this.browserTimeZone}\`).`;
    this.messages = [{
      role: 'assistant',
      content,
      blocks: this.parseMarkdownBlocks(content),
      provider: this.aiStatus?.provider || 'BUILT_IN',
      model: this.aiStatus?.modelName,
      timestamp: new Date()
    }];
  }

  sendQuickPrompt(prompt: string): void {
    this.activeView = 'chat';
    this.inputText = prompt;
    this.sendMessage();
  }

  onKeyDown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      this.sendMessage();
    }
  }

  sendMessage(): void {
    const trimmed = this.inputText.trim();
    if (!trimmed || this.isSending) {
      return;
    }

    const history: AiChatTurn[] = this.messages
      .filter(m => m.provider !== 'ERROR')
      .slice(-8)
      .map(m => ({ role: m.role, content: m.content }));

    this.messages.push({
      role: 'user',
      content: trimmed,
      blocks: this.parseMarkdownBlocks(trimmed),
      timestamp: new Date()
    });
    this.inputText = '';
    this.isSending = true;
    this.scrollToBottom();

    this.aiService.chat(trimmed, history, this.currentSessionId).subscribe({
      next: res => {
        this.isSending = false;
        if (res.sessionId) {
          this.currentSessionId = res.sessionId;
          this.currentSessionTitle = res.sessionTitle || this.currentSessionTitle;
        }
        this.messages.push({
          role: 'assistant',
          content: res.reply,
          blocks: this.parseMarkdownBlocks(res.reply),
          provider: res.provider,
          model: res.model,
          usedFallback: res.usedFallback,
          timeZoneLabel: res.timeZone,
          timestamp: res.timestamp || new Date()
        });
        this.loadSessions(false);
        this.scrollToBottom();
      },
      error: err => {
        this.isSending = false;
        const msg = err?.error?.message || 'Could not reach the assistant right now. Please try again.';
        this.messages.push({
          role: 'assistant',
          content: msg,
          blocks: this.parseMarkdownBlocks(msg),
          provider: 'ERROR',
          timestamp: new Date()
        });
        this.scrollToBottom();
      }
    });
  }

  copyFullConversation(): void {
    if (this.messages.length === 0) {
      return;
    }
    const header = [
      `${this.assistantTitle} — Full Conversation`,
      this.currentSessionTitle ? `Session: ${this.currentSessionTitle}` : null,
      `Timezone: ${this.browserTimeZone}`,
      '----------------------------------------'
    ].filter(Boolean).join('\n');

    const body = this.messages.map(m => {
      const speaker = m.role === 'user' ? 'You' : this.assistantTitle;
      const meta = m.role === 'assistant' && m.provider && m.provider !== 'ERROR'
        ? ` [${m.usedFallback ? 'Live DB Fallback' : (m.provider === 'BUILT_IN' ? 'Live DB' : m.provider)}]`
        : '';
      return `${speaker}${meta}:\n${m.content}`;
    }).join('\n\n========================================\n\n');

    const fullText = `${header}\n\n${body}`;
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(fullText).then(() => {
        this.copiedFullChat = true;
        this.toastService.success('Full conversation copied!');
        setTimeout(() => {
          this.copiedFullChat = false;
        }, 2000);
      }).catch(() => {
        this.toastService.info('Copy unavailable in this browser context.');
      });
    } else {
      this.toastService.info('Copy unavailable in this browser context.');
    }
  }

  copyMessage(content: string, index: number): void {
    const finish = () => {
      this.copiedIndex = index;
      setTimeout(() => {
        if (this.copiedIndex === index) {
          this.copiedIndex = null;
        }
      }, 1800);
    };
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(content).then(finish).catch(() => {
        this.toastService.info('Copy unavailable in this browser context.');
      });
    } else {
      this.toastService.info('Copy unavailable in this browser context.');
    }
  }

  close(): void {
    this.closed.emit();
  }

  parseMarkdownBlocks(content: string): ContentBlock[] {
    const lines = (content || '').replace(/\r\n/g, '\n').split('\n');
    const blocks: ContentBlock[] = [];
    let i = 0;

    while (i < lines.length) {
      const line = lines[i];
      const trimmed = line.trim();

      if (!trimmed) {
        if (blocks.length > 0 && blocks[blocks.length - 1].type !== 'spacer') {
          blocks.push({ type: 'spacer' });
        }
        i++;
        continue;
      }

      if (trimmed.startsWith('|') && i + 1 < lines.length && lines[i + 1].trim().startsWith('|') && lines[i + 1].includes('---')) {
        const headers = this.splitTableRow(trimmed);
        i += 2;
        const rows: string[][] = [];
        while (i < lines.length && lines[i].trim().startsWith('|')) {
          rows.push(this.splitTableRow(lines[i].trim()));
          i++;
        }
        blocks.push({ type: 'table', headers, rows });
        continue;
      }

      if (trimmed.startsWith('### ')) {
        blocks.push({ type: 'heading', text: trimmed.substring(4).trim() });
      } else if (trimmed.startsWith('## ')) {
        blocks.push({ type: 'heading', text: trimmed.substring(3).trim() });
      } else if (trimmed.startsWith('• ') || trimmed.startsWith('- ') || trimmed.startsWith('* ')) {
        blocks.push({ type: 'bullet', text: trimmed.substring(2).trim() });
      } else {
        blocks.push({ type: 'paragraph', text: line });
      }
      i++;
    }
    return blocks;
  }

  private splitTableRow(row: string): string[] {
    return row
      .replace(/^\|/, '')
      .replace(/\|$/, '')
      .split('|')
      .map(cell => cell.trim());
  }

  formatInline(text?: string): InlinePart[] {
    const raw = text || '';
    const parts: InlinePart[] = [];
    const regex = /(\*\*[^*]+\*\*|`[^`]+`|_[^_]+_)/g;
    let lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = regex.exec(raw)) !== null) {
      if (match.index > lastIndex) {
        parts.push({ text: raw.slice(lastIndex, match.index), bold: false, code: false, italic: false });
      }
      const token = match[0];
      if (token.startsWith('**')) {
        parts.push({ text: token.slice(2, -2), bold: true, code: false, italic: false });
      } else if (token.startsWith('`')) {
        parts.push({ text: token.slice(1, -1), bold: false, code: true, italic: false });
      } else {
        parts.push({ text: token.slice(1, -1), bold: false, code: false, italic: true });
      }
      lastIndex = regex.lastIndex;
    }
    if (lastIndex < raw.length) {
      parts.push({ text: raw.slice(lastIndex), bold: false, code: false, italic: false });
    }
    return parts;
  }

  trackByIndex(index: number): number {
    return index;
  }

  private scrollToBottom(): void {
    setTimeout(() => {
      const el = this.messagesContainer?.nativeElement;
      if (el) {
        el.scrollTop = el.scrollHeight;
      }
    }, 40);
  }
}
