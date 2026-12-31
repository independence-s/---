<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishEmoji, formatPrice } from '../catalog'
import { confirmOrderPickup, formatPickupNumber, orderLabel, type Order, type OrderDetail, type OrderStatus } from '../orders'
import OrderPaymentSummary from '../components/OrderPaymentSummary.vue'
import { useOrderUpdates } from '../useOrderUpdates'

const { staff } = defineProps<{ staff: boolean }>()
const endpoint = computed(() => staff ? '/staff/orders' : '/orders')
const route = useRoute()
const orders = ref<Order[]>([])
const activeId = ref<number | null>(null)
const detail = ref<OrderDetail | null>(null)
const loading = ref(false)
const acting = ref(false)
const errorText = ref('')
const readError = ref('')
const reason = ref('')
const pickupOpen = ref(false)
const pickupTarget = ref<OrderDetail | null>(null)
const pickupError = ref('')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })
let request: AbortController | undefined
let refreshRetry: number | undefined
let refreshQueued = false
let active = true

type Action = 'reject' | 'cancel' | 'ready' | 'void' | 'no-show' | 'confirm-pickup'

const actionMessage: Record<Action, string> = {
  reject: '已拒单',
  cancel: '订单已取消',
  ready: '已标记备餐完成',
  void: '订单已作废',
  'no-show': '已标记未取餐',
  'confirm-pickup': '已确认交付',
}

const stepIndex = computed(() => {
  const status = detail.value?.order.status
  if (status === 'PENDING' || status === 'PREPARING') return 0
  if (status === 'READY') return 1
  // Element Plus marks only the steps before the active index as finished.
  if (status === 'COMPLETED') return 3
  return -1
})

const pickupHint = computed(() => {
  const order = detail.value?.order
  if (!order) return ''
  if (order.status === 'READY') {
    if (!staff) return '请到店出示这张订单页，由商家核验后确认取餐。'
    return order.pickupNumber === null ? '核对师生订单页上的旧版取餐码。' : '按号叫餐，交付前核对师生的订单页。'
  }
  if (order.status === 'PENDING' || order.status === 'PREPARING') {
    return staff ? '' : '请等商家叫号后取餐。'
  }
  return ''
})

const pickupStillReady = computed(() => detail.value?.order.id === pickupTarget.value?.order.id
  && detail.value?.order.status === 'READY')

function statusClass(status: OrderStatus) {
  return `status-${status.toLowerCase()}`
}

function selectOrder(id: number | null) {
  if (activeId.value === id) return
  activeId.value = id
  detail.value = null
  reason.value = ''
  pickupOpen.value = false
}

function refreshInBackground() {
  if (!active || document.hidden) return
  if (request || acting.value) {
    refreshQueued = true
    return
  }
  refreshQueued = false
  void load(undefined, true)
}

async function load(id?: number, quiet = false) {
  if (!active) return
  window.clearTimeout(refreshRetry)
  request?.abort()
  const controller = new AbortController()
  request = controller
  const { signal } = controller
  const path = endpoint.value
  if (!quiet) {
    loading.value = true
    readError.value = ''
    errorText.value = ''
  }
  try {
    if (id === undefined) {
      const result = await api<Order[]>(path, { signal })
      if (signal.aborted) return
      orders.value = result
      const desiredId = activeId.value ?? Number(route.query.order)
      selectOrder(result.find(order => order.id === desiredId)?.id ?? result[0]?.id ?? null)
    } else {
      selectOrder(id)
    }
    if (activeId.value !== null) {
      const result = await api<OrderDetail>(`${path}/${activeId.value}`, { signal })
      if (signal.aborted) return
      detail.value = result
    }
    readError.value = ''
  } catch (error) {
    if (signal.aborted) return
    const expired = error instanceof ApiError && (error.status === 401 || error.status === 403)
    if (!quiet || expired) {
      readError.value = errorMessage(error, '订单加载失败，请重试。')
    } else if (!document.hidden) {
      refreshRetry = window.setTimeout(refreshInBackground, 3_000)
    }
  } finally {
    if (request === controller) {
      request = undefined
      if (!quiet) loading.value = false
      if (refreshQueued) refreshInBackground()
    }
  }
}

function openPickup() {
  if (detail.value?.order.status !== 'READY') return
  pickupTarget.value = detail.value
  pickupError.value = ''
  pickupOpen.value = true
}

function clearPickupTarget() {
  if (!pickupOpen.value) pickupTarget.value = null
}

async function transition(action: Action) {
  const inlinePickup = action === 'confirm-pickup'
  const order = (inlinePickup ? pickupTarget.value : detail.value)?.order
  if (!order || acting.value || loading.value || (inlinePickup && !pickupStillReady.value)) return
  if (action === 'no-show' && !window.confirm('确认本餐段已经结束，且这份餐仍未领取？')) return
  const path = endpoint.value
  acting.value = true
  request?.abort()
  errorText.value = ''
  pickupError.value = ''
  try {
    let options: RequestInit = { method: 'POST' }
    if (action === 'reject' || action === 'void') {
      options = json('POST', { reason: reason.value.trim() })
    } else if (action === 'no-show') {
      options = json('POST', { mealEnded: true })
    }
    const updated = inlinePickup ? await confirmOrderPickup(order)
      : await api<Order>(`${path}/${order.id}/${action}`, options)
    if (!active || endpoint.value !== path) return
    orders.value = orders.value.map(item => item.id === updated.id ? updated : item)
    if (detail.value?.order.id === updated.id) detail.value = { ...detail.value, order: updated }
    if (inlinePickup) pickupOpen.value = false
    reason.value = ''
    ElMessage.success(action === 'ready' && updated.pickupNumber !== null
      ? `请叫 ${formatPickupNumber(updated.pickupNumber)} 号取餐`
      : actionMessage[action])
    await load(undefined, true)
  } catch (error) {
    if (!active || endpoint.value !== path) return
    if (error instanceof ApiError && error.status === 409) await load()
    if (inlinePickup) pickupError.value = errorMessage(error, '确认交付失败，请重试。')
    else errorText.value = errorMessage(error, '订单更新失败，请重试。')
  } finally {
    acting.value = false
    if (refreshQueued) refreshInBackground()
  }
}

watch([endpoint, () => route.query.order], ([path], [previousPath]) => {
  if (route.name !== 'orders' && route.name !== 'staff-orders') return
  if (path !== previousPath) orders.value = []
  selectOrder(null)
  void load()
})
onMounted(() => load())
onUnmounted(() => {
  active = false
  window.clearTimeout(refreshRetry)
  request?.abort()
})
useOrderUpdates(() => endpoint.value, refreshInBackground)
</script>

<template>
  <section class="page-heading">
    <div>
      <p class="eyebrow">{{ staff ? 'ORDER QUEUE · 商家订单' : 'MY ORDERS · 我的订单' }}</p>
      <h1>{{ staff ? '商家订单' : '我的订单' }}</h1>
      <p class="subheading">{{ staff ? '备餐、叫号和交付。' : '查看取餐号、订单进度和操作记录。' }}</p>
    </div>
    <el-button round :loading="loading" :disabled="acting" @click="load()">
      <el-icon style="margin-right: .35rem"><Refresh /></el-icon>刷新订单
    </el-button>
  </section>

  <p v-if="errorText || readError" class="alert" role="alert">{{ errorText || readError }}</p>
  <p v-if="loading && !orders.length" class="muted" role="status">加载订单中…</p>
  <el-empty v-else-if="!orders.length && !loading && !errorText && !readError" description="还没有订单" />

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

      <div v-if="staff && stepIndex >= 0 && stepIndex < 2" class="order-actions">
        <div class="action-row">
          <el-button v-if="stepIndex === 0" type="primary" round :disabled="acting || loading"
            @click="transition('ready')">备餐完成</el-button>
          <el-button v-else type="primary" round :disabled="acting || loading" @click="openPickup">核验交付</el-button>
        </div>
        <details class="order-secondary">
          <summary>{{ detail.order.status === 'PENDING' ? '拒单' : '其他操作' }}</summary>
          <form v-if="detail.order.status === 'PENDING'" class="action-form" @submit.prevent="transition('reject')">
            <label class="field">
              <span>拒单原因</span>
              <el-input v-model="reason" maxlength="240" placeholder="请填写拒单原因" :disabled="acting || loading" />
            </label>
            <el-button round :disabled="acting || loading || !reason.trim()" native-type="submit">拒单</el-button>
          </form>
          <template v-else>
            <form class="action-form" @submit.prevent="transition('void')">
              <label class="field">
                <span>作废原因</span>
                <el-input v-model="reason" maxlength="240" placeholder="请填写作废原因" :disabled="acting || loading" />
              </label>
              <el-button round :disabled="acting || loading || !reason.trim()" native-type="submit">作废订单</el-button>
            </form>
            <el-button v-if="detail.order.status === 'READY'" round :disabled="acting || loading"
              @click="transition('no-show')">标记未取餐</el-button>
          </template>
        </details>
      </div>
      <div v-else-if="detail.order.status === 'PENDING'" class="order-actions">
        <div class="action-row">
          <el-button round :disabled="acting || loading" @click="transition('cancel')">取消订单</el-button>
        </div>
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

  <el-dialog v-if="pickupTarget" v-model="pickupOpen" title="核验交付" width="min(30rem, calc(100vw - 2rem))"
    append-to-body align-center :close-on-click-modal="false" :close-on-press-escape="!acting" :show-close="!acting"
    @closed="clearPickupTarget">
    <p class="subheading">对照师生订单页上的订单号、取餐号和菜品。</p>
    <p><strong>订单 #{{ pickupTarget.order.id }}</strong></p>
    <p v-if="pickupTarget.order.pickupNumber !== null">取餐号 {{ formatPickupNumber(pickupTarget.order.pickupNumber) }} · {{ pickupTarget.order.pickupBizDate }}</p>
    <p v-else>旧版取餐码 {{ pickupTarget.order.pickupCode }}</p>
    <ul class="detail-lines">
      <li v-for="item in pickupTarget.items" :key="item.dishId" class="detail-line">
        <span class="detail-line__name">{{ item.dishName }}</span>
        <span class="detail-line__qty">×{{ item.quantity }}</span>
      </li>
    </ul>
    <OrderPaymentSummary :order="pickupTarget.order" />
    <p v-if="pickupError || !pickupStillReady" class="alert" role="alert">
      {{ pickupError || '订单状态已变化，请关闭弹窗后查看订单进度。' }}
    </p>
    <template #footer>
      <el-button round :disabled="acting" @click="pickupOpen = false">取消</el-button>
      <el-button type="primary" round :loading="acting" :disabled="!pickupStillReady" @click="transition('confirm-pickup')">
        已核对并确认交付
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.order-secondary summary { cursor: pointer; color: var(--muted); width: fit-content; }
.order-secondary .action-form { margin-top: .65rem; }
.order-secondary > .el-button { margin-top: .65rem; }
</style>
