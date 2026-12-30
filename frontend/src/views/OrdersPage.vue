<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishEmoji, formatPrice } from '../catalog'
import { formatPickupNumber, orderLabel, type Order, type OrderDetail, type OrderStatus } from '../orders'
import OrderPaymentSummary from '../components/OrderPaymentSummary.vue'

const { staff } = defineProps<{ staff: boolean }>()
const endpoint = staff ? '/staff/orders' : '/orders'
const route = useRoute()
const router = useRouter()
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

const actionMessage: Record<Action, string> = {
  accept: '已接单',
  reject: '已拒单',
  cancel: '订单已取消',
  ready: '已标记备餐完成',
  void: '订单已作废',
  'no-show': '已标记未取餐',
}

const stepIndex = computed(() => {
  const status = detail.value?.order.status
  if (status === 'PENDING') return 0
  if (status === 'PREPARING') return 1
  if (status === 'READY') return 2
  if (status === 'COMPLETED') return 3
  return -1
})

const pickupHint = computed(() => {
  const order = detail.value?.order
  if (!order) return ''
  if (order.status === 'READY') {
    if (!staff) return '请到店出示这张订单页。'
    return order.pickupNumber === null ? '核对师生订单页上的旧版取餐码。' : '按号叫餐，交付前核对师生的订单页。'
  }
  if (order.status === 'PENDING' || order.status === 'PREPARING') {
    return staff ? '' : '请等商家叫号后取餐。'
  }
  return ''
})

function statusClass(status: OrderStatus) {
  return `status-${status.toLowerCase()}`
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
  if (!detail.value || acting.value) return
  if (action === 'no-show' && !window.confirm('确认本餐段已经结束，且这份餐仍未领取？')) return
  acting.value = true
  errorText.value = ''
  try {
    let options: RequestInit = { method: 'POST' }
    if (action === 'reject' || action === 'void') {
      options = json('POST', { reason: reason.value.trim() })
    } else if (action === 'no-show') {
      options = json('POST', { mealEnded: true })
    }
    const updated = await api<Order>(`${endpoint}/${detail.value.order.id}/${action}`, options)
    reason.value = ''
    await load(updated.id)
    ElMessage.success(action === 'ready' && updated.pickupNumber !== null
      ? `请叫 ${formatPickupNumber(updated.pickupNumber)} 号取餐`
      : actionMessage[action])
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await load()
    errorText.value = errorMessage(error, '订单更新失败，请重试。')
  } finally {
    acting.value = false
  }
}

onMounted(() => load())
onUnmounted(() => request?.abort())
</script>

<template>
  <section class="page-heading">
    <div>
      <p class="eyebrow">{{ staff ? 'ORDER QUEUE · 商家订单' : 'MY ORDERS · 我的订单' }}</p>
      <h1>{{ staff ? '商家订单' : '我的订单' }}</h1>
      <p class="subheading">{{ staff ? '接单、备餐、叫号和交付。' : '查看取餐号、订单进度和操作记录。' }}</p>
    </div>
    <el-button round :loading="loading" @click="load()">
      <el-icon style="margin-right: .35rem"><Refresh /></el-icon>刷新订单
    </el-button>
  </section>

  <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
  <p v-if="loading && !orders.length" class="muted" role="status">加载订单中…</p>
  <el-empty v-else-if="!orders.length && !loading && !errorText" description="还没有订单" />

  <div v-if="orders.length" class="orders-layout">
    <section class="panel order-list-panel" aria-label="订单列表" :aria-busy="loading">
      <div class="panel-heading">
        <h2>订单列表</h2>
        <span class="count-badge">{{ orders.length }}</span>
      </div>
      <ul class="order-cards">
        <li v-for="order in orders" :key="order.id">
          <button
            type="button"
            class="order-card"
            :class="{ 'is-active': activeId === order.id }"
            :aria-pressed="activeId === order.id"
            :disabled="acting"
            @click="load(order.id)"
          >
            <div class="order-card__top">
              <span class="order-id">
                {{ staff ? `订单 #${order.id}` : order.stallName }}
                <span v-if="order.pickupNumber !== null"> · {{ formatPickupNumber(order.pickupNumber) }} 号</span>
              </span>
              <span class="status-chip" :class="statusClass(order.status)">{{ orderLabel[order.status] }}</span>
            </div>
            <div class="order-card__meta">
              <span>{{ dateFormat.format(new Date(order.createdAt)) }}</span>
              <strong>{{ formatPrice(order.total) }}</strong>
            </div>
          </button>
        </li>
      </ul>
    </section>

    <section v-if="detail" class="panel order-detail-panel" aria-label="订单明细">
      <div class="detail-top">
        <div>
          <p class="eyebrow">ORDER DETAIL</p>
          <h2>订单 #{{ detail.order.id }}</h2>
          <p class="subheading">{{ detail.order.canteenName }} · {{ detail.order.floorNumber }} 楼 · {{ detail.order.stallName }}</p>
        </div>
        <span class="status-chip" :class="statusClass(detail.order.status)">{{ orderLabel[detail.order.status] }}</span>
      </div>

      <el-steps v-if="stepIndex >= 0" :active="stepIndex" finish-status="success" align-center class="order-steps">
        <el-step title="待接单" />
        <el-step title="备餐中" />
        <el-step title="待取餐" />
        <el-step title="已取餐" />
      </el-steps>

      <div v-if="detail.order.pickupNumber !== null || detail.order.pickupCode" class="pickup-ticket">
        <span class="pickup-ticket__label">{{ detail.order.pickupNumber !== null ? '取餐号' : '旧版取餐码' }}</span>
        <span class="pickup-ticket__code">{{ detail.order.pickupNumber !== null
          ? formatPickupNumber(detail.order.pickupNumber) : detail.order.pickupCode }}</span>
        <span v-if="detail.order.pickupBizDate" class="pickup-ticket__hint">{{ detail.order.pickupBizDate }}</span>
        <span v-if="pickupHint" class="pickup-ticket__hint">{{ pickupHint }}</span>
      </div>

      <p v-if="detail.order.reason" class="alert">处理原因：{{ detail.order.reason }}</p>
      <p v-if="detail.order.deliveredAt" class="delivery-time">
        交付时间：{{ dateFormat.format(new Date(detail.order.deliveredAt)) }}
      </p>

      <ul class="detail-lines">
        <li v-for="item in detail.items" :key="item.dishId" class="detail-line">
          <span class="detail-line__emoji" aria-hidden="true">{{ dishEmoji(item.dishName) }}</span>
          <span class="detail-line__name">{{ item.dishName }}</span>
          <span class="detail-line__qty">×{{ item.quantity }}</span>
          <span class="detail-line__price">{{ formatPrice(item.unitPrice) }}</span>
        </li>
      </ul>
      <OrderPaymentSummary :order="detail.order" />

      <div v-if="detail.order.status === 'PENDING' && staff" class="order-actions">
        <div class="action-row">
          <el-button type="primary" round :disabled="acting || loading" @click="transition('accept')">接单</el-button>
        </div>
        <form class="action-form" @submit.prevent="transition('reject')">
          <label class="field">
            <span>拒单原因</span>
            <el-input v-model="reason" maxlength="240" placeholder="请填写拒单原因" :disabled="acting || loading" />
          </label>
          <el-button round :disabled="acting || loading || !reason.trim()" native-type="submit">拒单</el-button>
        </form>
      </div>
      <div v-else-if="detail.order.status === 'PENDING'" class="order-actions">
        <div class="action-row">
          <el-button round :disabled="acting || loading" @click="transition('cancel')">取消订单</el-button>
        </div>
      </div>
      <div v-else-if="detail.order.status === 'PREPARING' && staff" class="order-actions">
        <div class="action-row">
          <el-button type="primary" round :disabled="acting || loading" @click="transition('ready')">备餐完成</el-button>
        </div>
        <form class="action-form" @submit.prevent="transition('void')">
          <label class="field">
            <span>作废原因</span>
            <el-input v-model="reason" maxlength="240" placeholder="请填写作废原因" :disabled="acting || loading" />
          </label>
          <el-button round :disabled="acting || loading || !reason.trim()" native-type="submit">作废订单</el-button>
        </form>
      </div>
      <div v-else-if="detail.order.status === 'READY' && staff" class="order-actions">
        <div class="action-row">
          <el-button type="primary" round :disabled="acting || loading"
            @click="router.push({ name: 'staff-pickup', query: { order: detail.order.id } })">前往取餐核验</el-button>
          <el-button round :disabled="acting || loading" @click="transition('no-show')">标记未取餐</el-button>
        </div>
        <form class="action-form" @submit.prevent="transition('void')">
          <label class="field">
            <span>作废原因</span>
            <el-input v-model="reason" maxlength="240" placeholder="请填写作废原因" :disabled="acting || loading" />
          </label>
          <el-button round :disabled="acting || loading || !reason.trim()" native-type="submit">作废订单</el-button>
        </form>
      </div>

      <section v-if="detail.events?.length" class="order-events" aria-label="操作记录">
        <h3>操作记录</h3>
        <el-timeline>
          <el-timeline-item
            v-for="event in detail.events"
            :key="event.id"
            :timestamp="dateFormat.format(new Date(event.createdAt))"
            placement="top"
          >
            {{ event.actorUsername }} · {{ event.previousStatus ? orderLabel[event.previousStatus] : '—' }} → {{ orderLabel[event.newStatus] }}
            <span v-if="event.reason">（{{ event.reason }}）</span>
          </el-timeline-item>
        </el-timeline>
      </section>
    </section>
  </div>
</template>
