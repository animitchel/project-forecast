export class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch('/api' + path, { ...init, credentials: 'same-origin' });
  if (!response.ok) {
    const details = await response.json().catch(() => null);
    const messages: Record<number, string> = {
      400: 'Check the submitted fields and try again.',
      401: 'Sign-in failed or your session has expired.',
      403: 'This action is unavailable for this account or session.',
      404: 'This market is unavailable.',
      429: 'Too many requests. Wait a minute and try again.',
    };
    throw new ApiError(response.status, details?.detail ?? messages[response.status] ?? 'Request could not be completed.');
  }
  return response.status === 204 ? undefined as T : response.json();
}

export async function post<T>(path: string, body?: unknown, key?: string): Promise<T> {
  const csrf = await api<{ header: string; token: string }>('/session/csrf');
  const headers = new Headers({ [csrf.header]: csrf.token });
  if (key) headers.set('Idempotency-Key', key);
  if (body !== undefined && !(body instanceof URLSearchParams)) headers.set('Content-Type', 'application/json');
  return api<T>(path, {
    method: 'POST', headers,
    body: body instanceof URLSearchParams ? body : body === undefined ? undefined : JSON.stringify(body),
  });
}

export function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : 'Could not reach the local exchange. Try again.';
}

export type Session = { username: string; authorities: string[] };
export type Outcome = 'YES' | 'NO';
export type Side = 'BUY' | 'SELL';
export type Market = { id: string; category: string; question: string; closesAt: string; status: 'OPEN' | 'CLOSED';
  automatic: boolean; openedAt: string | null; volume: number; yesAsk: number | null; noAsk: number | null };
export type Level = { outcome: Outcome; side: Side; price: number; quantity: number };
export type PayoutTerms = { winningPayout: number; voidPayout: number };
export type MarketDetail = { market: Market; levels: Level[]; lastTrade: string | null;
  rule: { version: number; evidenceSource: string; ruleText: string }; tradingPaused: boolean;
  settlementTerms: PayoutTerms | null; prints: { acceptedAt: string; outcome: Outcome; price: number; quantity: number }[] };
export type Position = { marketId: string; question: string; outcome: Outcome; available: number; reserved: number;
  category: string; winningPayout: number | null; voidPayout: number | null; finalized: boolean;
  cost: number | null; acquired: number | null; bidValue: number | null };
export type Order = { marketId: string; question: string; sequence: number; outcome: Outcome; side: Side;
  price: number; quantity: number; remaining: number };
export type Fill = { marketId: string; question: string; acceptedAt: string; side: Side; outcome: Outcome;
  price: number; quantity: number };
export type ClosedOrder = Omit<Order, 'remaining'> & {
  acceptedAt: string; status: 'FILLED' | 'CANCELLED'; filled: number; cancelled: number;
};
export type Portfolio = { available: number; reserved: number; positions: Position[]; orders: Order[]; fills: Fill[];
  closedOrders: ClosedOrder[]; performance: { marketId: string; question: string; net: number; complete: boolean }[] };
export type ActivityPage = { more: boolean; entries: (Fill & { kind: string; sequence: number; cursorId: string; cursorMaker: string })[] };
export type JournalEntry = { id: string; question: string | null; acceptedAt: string | null; reason: string;
  availableDelta: number; reservedDelta: number };
export type Journal = { entries: JournalEntry[]; nextBefore: string | null };
export type SettlementReceipt = { id: string; question: string; outcome: Outcome; finalOutcome: Outcome | 'VOID';
  version: number; quantity: number; plannedCredits: number; receivedCredits: number | null;
  redeemedAt: string | null; status: 'REDEEMED' | 'PENDING' | 'BLOCKED' };
export type SettlementHistory = { entries: SettlementReceipt[]; nextBefore: string | null };
export type Submit = (path: string, body: unknown, message: (result: number) => string) => Promise<void>;
