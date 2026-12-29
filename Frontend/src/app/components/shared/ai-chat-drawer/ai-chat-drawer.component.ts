import { Component, ElementRef, EventEmitter, HostListener, Input, OnChanges, Output, SimpleChanges, ViewChild, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AiAssistantService, AiChatTurn, AiStatus } from '../../../services/ai-assistant.service';
import { Constants } from '../../../utils/constant';

interface ChatMessageItem {
  role: 'user' | 'assistant';
  content: string;
  provider?: string;
  model?: string;
  usedFallback?: boolean;
  timestamp: Date;
}

@Component({
  selector: 'app-ai-chat-drawer',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './ai-chat-drawer.component.html',
  styleUrl: './ai-chat-drawer.component.css'
})
export class AiChatDrawerComponent implements OnChanges {
  private readonly aiService = inject(AiAssistantService);

  @Input() isOpen = false;
  @Input() aiStatus: AiStatus | null = null;
  @Output() closed = new EventEmitter<void>();

  @ViewChild('messagesContainer') messagesContainer?: ElementRef<HTMLDivElement>;
  @ViewChild('chatInput') chatInput?: ElementRef<HTMLTextAreaElement>;

  readonly quickPrompts = Constants.AI.QUICK_PROMPTS;
  readonly pageLabels = Constants.RBAC.PAGE_LABELS;

  messages: ChatMessageItem[] = [];
  inputText = '';
  isSending = false;
  showModules = false;

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['isOpen']?.currentValue) {
      if (this.messages.length === 0) {
        this.seedWelcomeMessage();
      }
      setTimeout(() => this.chatInput?.nativeElement?.focus(), 120);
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
    return 'Live DB Engine';
  }

  get allowedModuleNames(): string[] {
    const mods = this.aiStatus?.allowedModules || [];
    return mods.map(k => this.pageLabels[k] || k);
  }

  private seedWelcomeMessage(): void {
    const modulesCount = this.allowedModuleNames.length;
    const scopeLine = modulesCount > 0
      ? `I can answer live questions using data from the **${modulesCount} module(s)** you have VIEW access to.`
      : 'You currently do not have VIEW access to any modules.';
    this.messages = [{
      role: 'assistant',
      content: `Hello! I'm **${this.assistantTitle}**. ${scopeLine}\n\nClick a quick question below or type anything about your KRS data.`,
      provider: this.aiStatus?.provider || 'BUILT_IN',
      model: this.aiStatus?.modelName,
      timestamp: new Date()
    }];
  }

  sendQuickPrompt(prompt: string): void {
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
      .slice(-8)
      .map(m => ({ role: m.role, content: m.content }));

    this.messages.push({ role: 'user', content: trimmed, timestamp: new Date() });
    this.inputText = '';
    this.isSending = true;
    this.scrollToBottom();

    this.aiService.chat(trimmed, history).subscribe({
      next: res => {
        this.isSending = false;
        this.messages.push({
          role: 'assistant',
          content: res.reply,
          provider: res.provider,
          model: res.model,
          usedFallback: res.usedFallback,
          timestamp: new Date()
        });
        this.scrollToBottom();
      },
      error: err => {
        this.isSending = false;
        const msg = err?.error?.message || 'Could not reach the assistant right now. Please try again.';
        this.messages.push({
          role: 'assistant',
          content: msg,
          provider: 'ERROR',
          timestamp: new Date()
        });
        this.scrollToBottom();
      }
    });
  }

  clearChat(): void {
    this.messages = [];
    this.seedWelcomeMessage();
    this.scrollToBottom();
  }

  close(): void {
    this.closed.emit();
  }

  formatTextParts(content: string): Array<{ text: string; bold: boolean }> {
    const parts: Array<{ text: string; bold: boolean }> = [];
    const regex = /\*\*(.+?)\*\*/g;
    let lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = regex.exec(content || '')) !== null) {
      if (match.index > lastIndex) {
        parts.push({ text: content.slice(lastIndex, match.index), bold: false });
      }
      parts.push({ text: match[1], bold: true });
      lastIndex = regex.lastIndex;
    }
    if (lastIndex < (content || '').length) {
      parts.push({ text: content.slice(lastIndex), bold: false });
    }
    return parts;
  }

  getLines(content: string): string[] {
    return (content || '').split('\n');
  }

  private scrollToBottom(): void {
    setTimeout(() => {
      const el = this.messagesContainer?.nativeElement;
      if (el) {
        el.scrollTop = el.scrollHeight;
      }
    }, 30);
  }
}
