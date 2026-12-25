import { Injectable, inject, signal, computed } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Client, IMessage } from '@stomp/stompjs';
import { Observable, firstValueFrom } from 'rxjs';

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

const AUTHY_URL_KEY = 'vox_authy_url';

@Injectable({ providedIn: 'root' })
export class VoxService {
  private readonly http = inject(HttpClient);
  private stomp: Client | null = null;
  private typingTimers = new Map<string, ReturnType<typeof setTimeout>>();

  // In memory only: an XSS bug could read localStorage
  readonly token = signal<string | null>(null);
  readonly mfaToken = signal<string | null>(null);
  private refreshTimer?: ReturnType<typeof setTimeout>;
  private refreshing: Promise<void> | null = null;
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
    // The HttpOnly Authy cookie outlives a page reload; the access token does not
    if (localStorage.getItem(AUTHY_URL_KEY)) this.refresh().catch(() => {});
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
      this.http.post<{ accessToken?: string; mfaToken?: string }>(`${base}/api/auth/login`, { email, password }, { withCredentials: true }),
    );
    if (res.accessToken) this.connectWithToken(res.accessToken);
    else this.mfaToken.set(res.mfaToken ?? null);
  }

  async submitMfa(code: string): Promise<void> {
    const res = await firstValueFrom(
      this.http.post<{ accessToken: string }>(
        `${this.authyUrl()}/api/auth/mfa/challenge`,
        { mfaToken: this.mfaToken(), code },
        { withCredentials: true },
      ),
    );
    this.mfaToken.set(null);
    this.connectWithToken(res.accessToken);
  }

  /** Concurrent callers share one request: Authy treats a second use of the same cookie as theft. */
  private refresh(): Promise<void> {
    this.refreshing ??= firstValueFrom(
      this.http.post<{ accessToken: string }>(`${this.authyUrl()}/api/auth/refresh`, {}, { withCredentials: true }),
    )
      .then(res => this.connectWithToken(res.accessToken))
      .finally(() => (this.refreshing = null));
    return this.refreshing;
  }

  /** Runs an API call, refreshing the token once if it has expired. */
  private async call<T>(request: () => Observable<T>): Promise<T> {
    try {
      return await firstValueFrom(request());
    } catch (e) {
      if ((e as HttpErrorResponse).status !== 401) throw e;
      try {
        await this.refresh();
      } catch {
        this.endSession();
        throw e;
      }
      return firstValueFrom(request());
    }
  }

  connectWithToken(jwt: string): void {
    const clean = jwt.replace(/^Bearer\s+/i, '').trim();
    if (!this.extractSubject(clean)) {
      throw new Error('Invalid JWT format (needs sub and exp claims).');
    }
    this.token.set(clean);
    clearTimeout(this.refreshTimer);
    const expiresInMs = this.payload(clean)!['exp'] as number * 1000 - Date.now();
    this.refreshTimer = setTimeout(() => this.refresh().catch(() => this.endSession()), Math.max(0, expiresInMs - 30_000));
    this.connect();
  }

  logout(): void {
    if (localStorage.getItem(AUTHY_URL_KEY)) {
      this.http.post(`${this.authyUrl()}/api/auth/logout`, {}, { headers: this.headers(), withCredentials: true })
        .subscribe({ error: () => {} });
      localStorage.removeItem(AUTHY_URL_KEY);
    }
    this.endSession();
  }

  private endSession(): void {
    this.disconnect();
    clearTimeout(this.refreshTimer);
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
        // Catch up on anything sent while disconnected
        this.loadConversations();
        const open = this.activePartner();
        if (open) this.openThread(open).catch(() => {});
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
      const list = await this.call(() =>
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
      const res = await this.call(() =>
        this.http.get<{ messages: VoxMessage[] }>(`/api/v1/messages/${encodeURIComponent(clean)}?page=1&limit=50`, {
          headers: this.headers(),
        }),
      );
      this.messages.set(res.messages);
      await this.call(() =>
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
    const msg = await this.call(() =>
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
    const uploaded = await this.call(() =>
      this.http.post<{ url: string }>('/api/v1/media/upload', form, { headers: this.headers() }),
    );
    const msg = await this.call(() =>
      this.http.post<VoxMessage>(
        '/api/v1/messages',
        { receiverId, content: caption.trim(), type: 'IMAGE', imageUrl: uploaded.url },
        { headers: this.headers() },
      ),
    );
    this.handleIncomingMessage(msg);
  }

  async deleteMessage(id: number): Promise<void> {
    await this.call(() => this.http.delete(`/api/v1/messages/${id}`, { headers: this.headers() }));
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
    const sub = jwt && this.payload(jwt)?.['sub'];
    return typeof sub === 'string' && sub ? sub : null;
  }

  private payload(jwt: string): Record<string, unknown> | null {
    try {
      const body = JSON.parse(atob(jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
      return typeof body.exp === 'number' ? body : null;
    } catch {
      return null;
    }
  }
}
