<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, ApiError, errorMessage, json } from '../api'
import { formatPrice } from '../catalog'
import { orderLabel, type Order, type OrderDetail, type OrderStatus } from '../orders'

const { staff } = defineProps<{ staff: boolean }>()
const endpoint = staff ? '/staff/orders' : '/orders'
const route = useRoute()
const orders = ref<Order[]>([])
const activeId = ref<number | null>(null)
const detail = ref<OrderDetail | null>(null)
const loading = ref(false)
const acting = ref(false)
const errorText = ref('')
const reason = ref('')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })
let request: AbortController | undefined

type Action = 'accept' | 'reject' | 'cancel' | 'ready' | 'void' | 'no-show'

function isActive(status: OrderStatus) {
  return status === 'PENDING' || status === 'PREPARING' || status === 'READY'
}

async function load(id?: number) {
  request?.abort()
  request = new AbortController()
  const signal = request.signal
  loading.value = true
  errorText.value = ''
  try {
    if (id === undefined) {
      const result = await api<Order[]>(endpoint, { signal })
      if (signal.aborted) return
      orders.value = result
      const desiredId = activeId.value ?? Number(route.query.order)
      activeId.value = result.find(order => order.id === desiredId)?.id ?? result[0]?.id ?? null
    } else {
      activeId.value = id
      detail.value = null
      reason.value = ''
    }
    if (activeId.value === null) {
      detail.value = null
      return
    }
    const result = await api<OrderDetail>(`${endpoint}/${activeId.value}`, { signal })
    if (!signal.aborted) detail.value = result
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '订单加载失败，请重试。')
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

async function transition(action: Action) {
  if (!detail.value) return
  acting.value = true
  errorText.value = ''
  try {
    const options = action === 'reject' || action === 'void'
      ? json('POST', { reason: reason.value.trim() })
      : { method: 'POST' }
    const updated = await api<Order>(`${endpoint}/${detail.value.order.id}/${action}`, options)
    reason.value = ''
    await load(updated.id)
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await load()
    errorText.value = errorMessage(error, '订单更新失败，请重试。')
  } finally {
    acting.value = false
  }
}

async function confirmDelivery() {
  if (!detail.value) return
  const orderId = detail.value.order.id
  const code = detail.value.order.pickupCode
  if (!code) return
  acting.value = true
  errorText.value = ''
  try {
    await api<Order>(`/staff/pickup-codes/${encodeURIComponent(code)}/confirm`, { method: 'POST' })
    await load(orderId)
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await load(orderId)
    errorText.value = errorMessage(error, '确认交付失败，请重试。')
  } finally {
    acting.value = false
  }
}

onMounted(() => load())
onUnmounted(() => request?.abort())
</script>

<template>
  <div class="section-heading orders-heading">
    <h1>{{ staff ? '窗口订单' : '我的订单' }}</h1>
    <button type="button" class="secondary" :disabled="acting || loading" @click="load()">刷新订单</button>
  </div>
  <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
  <p v-if="loading" class="muted" role="status">加载订单中…</p>
  <p v-else-if="!orders.length && !errorText" class="muted">暂无订单。</p>

  <div v-if="orders.length" class="orders-grid">
    <section class="panel" aria-label="订单列表" :aria-busy="loading">
      <ul class="stall-list">
        <li v-for="order in orders" :key="order.id">
          <button
            type="button"
            class="stall-button order-list-button"
            :aria-pressed="activeId === order.id"
            :disabled="acting"
            @click="load(order.id)"
          >
            <span>{{ staff ? `订单 #${order.id}` : order.stallName }}</span>
            <span class="tag" :class="{ mutedTag: !isActive(order.status) }">{{ orderLabel[order.status] }}</span>
            <small>{{ dateFormat.format(new Date(order.createdAt)) }}</small>
          </button>
        </li>
      </ul>
    </section>

    <section v-if="detail" class="panel menu" aria-label="订单明细">
      <div class="section-heading">
        <h2>订单 #{{ detail.order.id }}</h2>
        <span class="tag" :class="{ mutedTag: !isActive(detail.order.status) }">{{ orderLabel[detail.order.status] }}</span>
      </div>
      <p v-if="detail.order.reason" class="alert">处理原因：{{ detail.order.reason }}</p>
      <p v-if="detail.order.pickupCode" class="order-total">
        <span>取餐码</span>
        <strong class="price">{{ detail.order.pickupCode }}</strong>
      </p>
      <p v-if="detail.order.deliveredAt" class="muted">
        交付时间：{{ dateFormat.format(new Date(detail.order.deliveredAt)) }}
      </p>
      <ul class="dish-list">
        <li v-for="item in detail.items" :key="item.dishId" class="dish-row">
          <span class="dish-name">{{ item.dishName }}</span>
          <span>{{ formatPrice(item.unitPrice) }} × {{ item.quantity }}</span>
        </li>
      </ul>
      <p class="order-total">应付金额 <strong class="price">{{ formatPrice(detail.order.total) }}</strong></p>

      <div v-if="detail.order.status === 'PENDING' && staff" class="order-actions">
        <button class="primary" type="button" :disabled="acting || loading" @click="transition('accept')">接单</button>
        <form class="form" @submit.prevent="transition('reject')">
          <label class="field">
            <span>拒单原因</span>
            <input v-model="reason" maxlength="240" required :disabled="acting || loading">
          </label>
          <button class="secondary" type="submit" :disabled="acting || loading || !reason.trim()">拒单</button>
        </form>
      </div>
      <div v-else-if="detail.order.status === 'PENDING'" class="order-actions">
        <button class="secondary" type="button" :disabled="acting || loading" @click="transition('cancel')">
          取消订单
        </button>
      </div>
      <div v-else-if="detail.order.status === 'PREPARING' && staff" class="order-actions">
        <button class="primary" type="button" :disabled="acting || loading" @click="transition('ready')">备餐完成</button>
        <form class="form" @submit.prevent="transition('void')">
          <label class="field">
            <span>作废原因</span>
            <input v-model="reason" maxlength="240" required :disabled="acting || loading">
          </label>
          <button class="secondary" type="submit" :disabled="acting || loading || !reason.trim()">作废订单</button>
        </form>
      </div>
      <div v-else-if="detail.order.status === 'READY' && staff" class="order-actions">
        <button class="primary" type="button" :disabled="acting || loading" @click="confirmDelivery()">确认交付</button>
        <button class="secondary" type="button" :disabled="acting || loading" @click="transition('no-show')">标记未取餐</button>
        <form class="form" @submit.prevent="transition('void')">
          <label class="field">
            <span>作废原因</span>
            <input v-model="reason" maxlength="240" required :disabled="acting || loading">
          </label>
          <button class="secondary" type="submit" :disabled="acting || loading || !reason.trim()">作废订单</button>
        </form>
      </div>

      <section v-if="detail.events?.length" class="order-events" aria-label="操作记录">
        <h3>操作记录</h3>
        <ol>
          <li v-for="event in detail.events" :key="event.id">
            {{ dateFormat.format(new Date(event.createdAt)) }} · {{ event.actorUsername }} ·
            {{ event.previousStatus ? orderLabel[event.previousStatus] : '—' }} → {{ orderLabel[event.newStatus] }}
            <span v-if="event.reason">（{{ event.reason }}）</span>
          </li>
        </ol>
      </section>
    </section>
  </div>
</template>
