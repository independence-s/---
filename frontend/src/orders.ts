import { api, json } from './api'

export type OrderStatus =
  'PENDING' | 'PREPARING' | 'READY' | 'COMPLETED' | 'CANCELLED' | 'REJECTED' | 'VOIDED' | 'NO_SHOW'

export type PaymentMethod = 'ON_SITE' | 'SIMULATED'

export const orderLabel: Record<OrderStatus, string> = {
  PENDING: '待接单',
  PREPARING: '备餐中',
  READY: '待取餐',
  COMPLETED: '已取餐',
  CANCELLED: '已取消',
  REJECTED: '已拒绝',
  VOIDED: '已作废',
  NO_SHOW: '未取餐',
}

export interface Order {
  id: number
  stallId: number
  stallName: string
  canteenName: string
  floorNumber: number
  status: OrderStatus
  total: number
  reason: string | null
  pickupCode: string | null
  pickupNumber: number | null
  pickupBizDate: string | null
  deliveredAt: string | null
  createdAt: string
  paymentMethod: PaymentMethod
}

export function formatPickupNumber(number: number) {
  return String(number).padStart(3, '0')
}

export function confirmOrderPickup(order: Order) {
  const verification = order.pickupNumber === null
    ? { pickupCode: order.pickupCode }
    : { pickupNumber: order.pickupNumber, pickupBizDate: order.pickupBizDate, orderPageChecked: true }
  return api<Order>(`/staff/orders/${order.id}/confirm-pickup`, json('POST', verification))
}

export interface StateEvent {
  id: number
  actorId: number
  actorUsername: string
  previousStatus: OrderStatus | null
  newStatus: OrderStatus
  reason: string | null
  createdAt: string
}

export interface OrderDetail {
  order: Order
  items: { dishId: number; dishName: string; unitPrice: number; quantity: number }[]
  events: StateEvent[]
}
