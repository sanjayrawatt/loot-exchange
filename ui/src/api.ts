export type OrderStatus = 'PENDING' | 'STOCK_RESERVED' | 'CONFIRMED' | 'CANCELLING' | 'CANCELLED'

export interface OrderSummary {
  id: string
  customerId: string
  status: OrderStatus
  totalPaise: number
  cancelReason: string | null
  createdAt: string
  updatedAt: string
}

export interface TimelineEntry {
  at: string
  statusAfter: OrderStatus
  description: string
}

export interface Product {
  productId: string
  available: number
  reserved: number
}

export interface Wallet {
  customerId: string
  balancePaise: number
}

export interface NewOrder {
  customerId: string
  productId: string
  quantity: number
  unitPricePaise: number
}

interface ProblemDetail {
  detail?: string
  title?: string
}

export class ApiError extends Error {}

async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init?.headers },
  })
  if (!res.ok) {
    const problem: ProblemDetail = await res.json().catch((): ProblemDetail => ({}))
    throw new ApiError(problem.detail ?? problem.title ?? `${res.status} ${res.statusText}`)
  }
  return (await res.json()) as T
}

export const api = {
  recentOrders: () => request<OrderSummary[]>('/api/orders?limit=25'),
  timeline: (id: string) => request<TimelineEntry[]>(`/api/orders/${id}/events`),
  product: (id: string) => request<Product>(`/api/products/${id}`),
  wallet: (id: string) => request<Wallet>(`/api/wallets/${id}`),
  setStock: (id: string, available: number) =>
    request<Product>(`/api/products/${id}`, { method: 'PUT', body: JSON.stringify({ available }) }),
  setBalance: (id: string, balancePaise: number) =>
    request<Wallet>(`/api/wallets/${id}`, { method: 'PUT', body: JSON.stringify({ balancePaise }) }),
  placeOrder: (order: NewOrder) =>
    request<OrderSummary>('/api/orders', {
      method: 'POST',
      headers: { 'Idempotency-Key': crypto.randomUUID() },
      body: JSON.stringify({
        customerId: order.customerId,
        items: [{ productId: order.productId, quantity: order.quantity, unitPricePaise: order.unitPricePaise }],
      }),
    }),
}

export const rupees = (paise: number) =>
  `₹${(paise / 100).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
