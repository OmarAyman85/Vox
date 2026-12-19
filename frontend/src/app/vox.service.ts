import { Injectable, inject, signal, computed } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Client, IMessage } from '@stomp/stompjs';
import { firstValueFrom } from 'rxjs';

export interface VoxMessage {
  id: number;
  senderId: string;
  receiverId: string;
  type: 'TEXT' | 'IMAGE';
  content: string;
  imageUrl?: string | null;
  read: boolean;
  createdAt: string;
}

export interface ConversationSummary {
  partner: string;
  lastMessage: string;
  lastMessageType: string;
  lastSenderId: string;
  sentAt: string;
  unreadCount: number;
}

const TOKEN_KEY = 'vox_access_token';
const AUTHY_URL_KEY = 'vox_authy_url';

@Injectable({ providedIn: 'root' })
export class VoxService {
  private readonly http = inject(HttpClient);
  private stomp: Client | null = null;
  private typingTimers = new Map<string, ReturnType<typeof setTimeout>>();

  readonly token = signal<string | null>(localStorage.getItem(TOKEN_KEY));
  readonly authyUrl = signal<string>(localStorage.getItem(AUTHY_URL_KEY) || 'http://localhost:8080');
  readonly currentUser = computed(() => this.extractSubject(this.token()));
  readonly connected = signal(false);

  readonly conversations = signal<ConversationSummary[]>([]);
  readonly activePartner = signal<string | null>(null);
  readonly messages = signal<VoxMessage[]>([]);
  readonly typingPartners = signal<Record<string, boolean>>({});
  readonly loadingThread = signal(false);

  readonly totalUnread = computed(() =>
    this.conversations().reduce((sum, c) => sum + (c.unreadCount || 0), 0),
  );

  constructor() {
    if (this.token()) {
      this.connect();
      this.loadConversations();
    }
  }

  private headers(): HttpHeaders {
    const t = this.token();
    return t ? new HttpHeaders({ Authorization: `Bearer ${t}` }) : new HttpHeaders();
  }

  async loginWithAuthy(authyBaseUrl: string, email: string, password: string): Promise<void> {
    const base = authyBaseUrl.replace(/\/+$/, '');
    localStorage.setItem(AUTHY_URL_KEY, base);
    this.authyUrl.set(base);

    const res = await firstValueFrom(
      this.http.post<{ accessToken?: string; mfaToken?: string }>(`${base}/api/auth/login`, { email, password }),
    );
    if (!res.accessToken) {
      throw new Error(res.mfaToken ? 'MFA is enabled on this account — complete login in Authy and paste your JWT.' : 'No access token returned.');
    }
    this.connectWithToken(res.accessToken);
  }

  connectWithToken(jwt: string): void {
    const clean = jwt.replace(/^Bearer\s+/i, '').trim();
    if (!this.extractSubject(clean)) {
      throw new Error('Invalid JWT format (missing sub claim).');
    }
    localStorage.setItem(TOKEN_KEY, clean);
    this.token.set(clean);
    this.connect();
    this.loadConversations();
  }

  logout(): void {
    this.disconnect();
    localStorage.removeItem(TOKEN_KEY);
    this.token.set(null);
    this.conversations.set([]);
    this.activePartner.set(null);
    this.messages.set([]);
    this.typingPartners.set({});
  }

  private connect(): void {
    this.disconnect();
    const jwt = this.token();
    if (!jwt) return;

    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const brokerURL = `${protocol}//${window.location.host}/ws`;

    const client = new Client({
      brokerURL,
      connectHeaders: { Authorization: `Bearer ${jwt}` },
      reconnectDelay: 3000,
      onConnect: () => {
        this.connected.set(true);
        client.subscribe('/user/queue/dm', (frame: IMessage) => {
          const msg: VoxMessage = JSON.parse(frame.body);
          this.handleIncomingMessage(msg);
        });
        client.subscribe('/user/queue/typing', (frame: IMessage) => {
          const evt: { sender: string; typing: boolean } = JSON.parse(frame.body);
          this.handleTyping(evt.sender, evt.typing);
        });
        client.subscribe('/user/queue/read', (frame: IMessage) => {
          const evt: { reader: string } = JSON.parse(frame.body);
          if (this.activePartner() === evt.reader) {
            this.messages.update(list =>
              list.map(m => (m.receiverId === evt.reader ? { ...m, read: true } : m)),
            );
          }
        });
      },
      onDisconnect: () => this.connected.set(false),
      onWebSocketClose: () => this.connected.set(false),
    });

    client.activate();
    this.stomp = client;
  }

  private disconnect(): void {
    if (this.stomp) {
      this.stomp.deactivate();
      this.stomp = null;
    }
    this.connected.set(false);
  }

  async loadConversations(): Promise<void> {
    if (!this.token()) return;
    try {
      const list = await firstValueFrom(
        this.http.get<ConversationSummary[]>('/api/v1/conversations', { headers: this.headers() }),
      );
      this.conversations.set(list);
    } catch {
      // Ignore transient load error
    }
  }

  async openThread(partner: string): Promise<void> {
    const clean = partner.trim();
    if (!clean) return;
    this.activePartner.set(clean);
    this.loadingThread.set(true);
    try {
      const res = await firstValueFrom(
        this.http.get<{ messages: VoxMessage[] }>(`/api/v1/messages/${encodeURIComponent(clean)}?page=1&limit=50`, {
          headers: this.headers(),
        }),
      );
      this.messages.set(res.messages);
      await firstValueFrom(
        this.http.post(`/api/v1/messages/${encodeURIComponent(clean)}/read`, {}, { headers: this.headers() }),
      );
      this.conversations.update(list =>
        list.map(c => (c.partner === clean ? { ...c, unreadCount: 0 } : c)),
      );
    } finally {
      this.loadingThread.set(false);
    }
  }

  async sendText(content: string): Promise<void> {
    const receiverId = this.activePartner();
    if (!receiverId || !content.trim()) return;
    const msg = await firstValueFrom(
      this.http.post<VoxMessage>(
        '/api/v1/messages',
        { receiverId, content: content.trim(), type: 'TEXT' },
        { headers: this.headers() },
      ),
    );
    this.handleIncomingMessage(msg);
  }

  async sendImage(file: File, caption = ''): Promise<void> {
    const receiverId = this.activePartner();
    if (!receiverId) return;
    const form = new FormData();
    form.append('file', file);
    const uploaded = await firstValueFrom(
      this.http.post<{ url: string }>('/api/v1/media/upload', form, { headers: this.headers() }),
    );
    const msg = await firstValueFrom(
      this.http.post<VoxMessage>(
        '/api/v1/messages',
        { receiverId, content: caption.trim(), type: 'IMAGE', imageUrl: uploaded.url },
        { headers: this.headers() },
      ),
    );
    this.handleIncomingMessage(msg);
  }

  async deleteMessage(id: number): Promise<void> {
    await firstValueFrom(this.http.delete(`/api/v1/messages/${id}`, { headers: this.headers() }));
    this.messages.update(list => list.filter(m => m.id !== id));
    this.loadConversations();
  }

  sendTyping(typing: boolean): void {
    const receiverId = this.activePartner();
    if (!receiverId || !this.stomp?.connected) return;
    this.stomp.publish({
      destination: '/app/dm.typing',
      body: JSON.stringify({ receiverId, typing }),
    });
  }

  private handleIncomingMessage(msg: VoxMessage): void {
    const me = this.currentUser();
    const partner = msg.senderId === me ? msg.receiverId : msg.senderId;

    if (this.activePartner() === partner) {
      this.messages.update(list => (list.some(m => m.id === msg.id) ? list : [...list, msg]));
      if (msg.senderId === partner) {
        firstValueFrom(
          this.http.post(`/api/v1/messages/${encodeURIComponent(partner)}/read`, {}, { headers: this.headers() }),
        ).catch(() => {});
      }
    }

    this.conversations.update(list => {
      const existing = list.find(c => c.partner === partner);
      const unread =
        msg.senderId === partner && this.activePartner() !== partner
          ? (existing?.unreadCount ?? 0) + 1
          : existing?.unreadCount ?? 0;
      const updated: ConversationSummary = {
        partner,
        lastMessage: msg.type === 'IMAGE' ? (msg.content || '📷 Photo') : msg.content,
        lastMessageType: msg.type,
        lastSenderId: msg.senderId,
        sentAt: msg.createdAt,
        unreadCount: unread,
      };
      return [updated, ...list.filter(c => c.partner !== partner)];
    });
  }

  private handleTyping(sender: string, typing: boolean): void {
    const prev = this.typingTimers.get(sender);
    if (prev) clearTimeout(prev);
    this.typingPartners.update(map => ({ ...map, [sender]: typing }));
    if (typing) {
      this.typingTimers.set(
        sender,
        setTimeout(() => {
          this.typingPartners.update(map => ({ ...map, [sender]: false }));
        }, 3200),
      );
    }
  }

  private extractSubject(jwt: string | null): string | null {
    if (!jwt) return null;
    try {
      const parts = jwt.split('.');
      if (parts.length !== 3) return null;
      const payload = JSON.parse(atob(parts[1].replace(/-/g, '+').replace(/_/g, '/')));
      return typeof payload.sub === 'string' && payload.sub.length > 0 ? payload.sub : null;
    } catch {
      return null;
    }
  }
}
