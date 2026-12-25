import { Component, ElementRef, ViewChild, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { VoxService } from './vox.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './app.component.html',
})
export class AppComponent {
  readonly vox = inject(VoxService);

  @ViewChild('messageScroll') messageScroll?: ElementRef<HTMLDivElement>;

  // Auth form state
  readonly authMode = signal<'authy' | 'jwt'>('authy');
  authyUrlInput = this.vox.authyUrl();
  emailInput = '';
  passwordInput = '';
  jwtInput = '';
  mfaCode = '';
  readonly authError = signal<string | null>(null);
  readonly authBusy = signal(false);

  // Chat UI state
  searchQuery = signal('');
  newPartnerInput = '';
  readonly newChatOpen = signal(false);
  draft = '';
  readonly sendError = signal<string | null>(null);
  private typingTimeout: ReturnType<typeof setTimeout> | null = null;

  readonly filteredConversations = computed(() => {
    const q = this.searchQuery().trim().toLowerCase();
    const list = this.vox.conversations();
    return q ? list.filter(c => c.partner.toLowerCase().includes(q)) : list;
  });

  readonly activePartnerTyping = computed(() => {
    const p = this.vox.activePartner();
    return p ? !!this.vox.typingPartners()[p] : false;
  });

  async signInWithAuthy(): Promise<void> {
    this.authError.set(null);
    this.authBusy.set(true);
    try {
      if (this.vox.mfaToken()) await this.vox.submitMfa(this.mfaCode.trim());
      else await this.vox.loginWithAuthy(this.authyUrlInput, this.emailInput, this.passwordInput);
      this.mfaCode = '';
      this.passwordInput = '';
    } catch (e: unknown) {
      const msg = (e as { error?: { message?: string }; message?: string })?.error?.message
        ?? (e as { message?: string })?.message
        ?? 'Sign-in failed';
      this.authError.set(msg);
    } finally {
      this.authBusy.set(false);
    }
  }

  connectWithJwt(): void {
    this.authError.set(null);
    try {
      this.vox.connectWithToken(this.jwtInput);
      this.jwtInput = '';
    } catch (e: unknown) {
      this.authError.set((e as Error).message || 'Invalid JWT');
    }
  }

  async openChat(partner: string): Promise<void> {
    this.sendError.set(null);
    await this.vox.openThread(partner);
    this.scrollToBottom();
  }

  async startNewChat(): Promise<void> {
    const partner = this.newPartnerInput.trim();
    if (!partner) return;
    this.newPartnerInput = '';
    this.newChatOpen.set(false);
    await this.openChat(partner);
  }

  onDraftInput(): void {
    this.vox.sendTyping(true);
    if (this.typingTimeout) clearTimeout(this.typingTimeout);
    this.typingTimeout = setTimeout(() => this.vox.sendTyping(false), 1800);
  }

  async send(): Promise<void> {
    const text = this.draft.trim();
    if (!text) return;
    this.sendError.set(null);
    this.draft = '';
    this.vox.sendTyping(false);
    try {
      await this.vox.sendText(text);
      this.scrollToBottom();
    } catch (e: unknown) {
      this.draft = text;
      this.sendError.set((e as { error?: { message?: string } })?.error?.message ?? 'Failed to send message');
    }
  }

  async onFilePicked(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    this.sendError.set(null);
    try {
      await this.vox.sendImage(file, this.draft);
      this.draft = '';
      this.scrollToBottom();
    } catch (e: unknown) {
      this.sendError.set((e as { error?: { message?: string } })?.error?.message ?? 'Image upload failed');
    }
  }

  initials(id: string): string {
    return id.slice(0, 2).toUpperCase();
  }

  private scrollToBottom(): void {
    setTimeout(() => {
      const el = this.messageScroll?.nativeElement;
      if (el) el.scrollTop = el.scrollHeight;
    }, 30);
  }
}
