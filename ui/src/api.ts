export type Rarity = 'COMMON' | 'RARE' | 'EPIC' | 'LEGENDARY'
export type ItemState = 'OWNED' | 'ESCROWED'
export type ListingStatus = 'PENDING_ESCROW' | 'OPEN' | 'MATCHED' | 'SOLD' | 'CANCELLING' | 'CANCELLED' | 'REJECTED'
export type BuyOrderStatus = 'PENDING_HOLD' | 'OPEN' | 'MATCHED' | 'FILLED' | 'CANCELLING' | 'CANCELLED' | 'REJECTED'
export type OfferStatus =
  | 'ESCROWING_PROPOSER'
  | 'OFFERED'
  | 'ESCROWING_RECIPIENT'
  | 'SWAPPING'
  | 'COMPLETED'
  | 'RELEASING'
  | 'CANCELLED'
  | 'FAILED'

export interface Session {
  accessToken: string
  playerId: string
  roles: string[]
  expiresIn: number
}

export interface ItemType {
  typeId: string
  name: string
  rarity: Rarity
}

export interface Item {
  itemId: string
  typeId: string
  ownerId: string
  state: ItemState
  createdAt: string
}

export interface Wallet {
  playerId: string
  available: number
  held: number
}

export interface Listing {
  listingId: string
  sellerId: string
  itemId: string
  itemType: string | null
  price: number
  status: ListingStatus
  reason: string | null
  createdAt: string
}

export interface BuyOrder {
  buyOrderId: string
  buyerId: string
  itemType: string
  maxPrice: number
  status: BuyOrderStatus
  reason: string | null
  createdAt: string
}

export interface Trade {
  tradeId: string
  itemId: string
  itemType: string
  sellerId: string
  buyerId: string
  price: number
  fee: number
  status: 'SETTLING' | 'SETTLED' | 'FAILED'
  createdAt: string
}

export interface Level {
  price: number
  orders: number
}

export interface Ticker {
  itemType: string
  lastPrice: number | null
  high24h: number | null
  low24h: number | null
  trades24h: number
  volume24h: number
  bestAsk: number | null
  bestBid: number | null
}

export interface Snapshot {
  itemType: string
  book: { itemType: string; asks: Level[]; bids: Level[] }
  ticker: Ticker
  lastTrades: Trade[]
}

export interface Candle {
  bucket: string
  open: number
  high: number
  low: number
  close: number
  trades: number
  volume: number
}

export interface Offer {
  offerId: string
  proposerId: string
  recipientId: string
  proposerItems: string[]
  proposerCoins: number
  recipientItems: string[]
  recipientCoins: number
  status: OfferStatus
  reason: string | null
  createdAt: string
  expiresAt: string
}

export interface NewOffer {
  recipientId: string
  proposerItems: string[]
  proposerCoins: number
  recipientItems: string[]
  recipientCoins: number
}

interface ProblemDetail {
  detail?: string
  title?: string
}

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

const SESSION_KEY = 'loot-session'

export function loadSession(): Session | null {
  const raw = sessionStorage.getItem(SESSION_KEY)
  return raw ? (JSON.parse(raw) as Session) : null
}

export function saveSession(session: Session | null) {
  if (session) sessionStorage.setItem(SESSION_KEY, JSON.stringify(session))
  else sessionStorage.removeItem(SESSION_KEY)
}

let onUnauthorized: () => void = () => {}

export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler
}

async function request<T>(url: string, init?: RequestInit & { key?: boolean }): Promise<T> {
  const session = loadSession()
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  if (session) headers.Authorization = `Bearer ${session.accessToken}`
  if (init?.key) headers['Idempotency-Key'] = crypto.randomUUID()
  const res = await fetch(`/api${url}`, { ...init, headers })
  if (res.status === 401 && session) onUnauthorized()
  if (!res.ok) {
    const problem: ProblemDetail = await res.json().catch((): ProblemDetail => ({}))
    throw new ApiError(res.status, problem.detail ?? problem.title ?? `${res.status} ${res.statusText}`)
  }
  return (await res.json()) as T
}

const post = <T>(url: string, body?: object, key = false) =>
  request<T>(url, { method: 'POST', body: body ? JSON.stringify(body) : undefined, key })
const put = <T>(url: string, body: object) => request<T>(url, { method: 'PUT', body: JSON.stringify(body) })

export const api = {
  login: (playerId: string, password: string) => post<Session>('/auth/login', { playerId, password }),
  signup: (playerId: string, password: string) => post<Session>('/auth/signup', { playerId, password }),

  itemTypes: () => request<ItemType[]>('/item-types'),
  items: (playerId: string) => request<Item[]>(`/players/${playerId}/items`),
  wallet: (playerId: string) => request<Wallet>(`/wallets/${playerId}`),

  myListings: () => request<Listing[]>('/me/listings?limit=30'),
  myBuyOrders: () => request<BuyOrder[]>('/me/buy-orders?limit=30'),
  placeListing: (itemId: string, price: number) => post<Listing>('/listings', { itemId, price }, true),
  placeBuyOrder: (itemType: string, maxPrice: number) => post<BuyOrder>('/buy-orders', { itemType, maxPrice }, true),
  cancelListing: (id: string) => request<Listing>(`/listings/${id}`, { method: 'DELETE' }),
  cancelBuyOrder: (id: string) => request<BuyOrder>(`/buy-orders/${id}`, { method: 'DELETE' }),

  candles: (type: string) => request<Candle[]>(`/market/${type}/candles?interval=1m&limit=40`),

  myOffers: () => request<Offer[]>('/me/offers?limit=20'),
  propose: (offer: NewOffer) => post<Offer>('/offers', offer, true),
  acceptOffer: (id: string) => post<Offer>(`/offers/${id}/accept`),
  declineOffer: (id: string) => post<Offer>(`/offers/${id}/decline`),
  cancelOffer: (id: string) => post<Offer>(`/offers/${id}/cancel`),

  putItemType: (typeId: string, name: string, rarity: Rarity) => put<ItemType>(`/item-types/${typeId}`, { name, rarity }),
  mint: (typeId: string, ownerId: string) => post<Item>('/items', { typeId, ownerId }),
  setCoins: (playerId: string, available: number) => put<Wallet>(`/wallets/${playerId}`, { available }),
}

export const coins = (n: number) => `${n.toLocaleString('en-IN')} ¢`

export const shortId = (id: string) => id.slice(0, 8)

export const errorText = (e: unknown) => (e instanceof Error ? e.message : String(e))
