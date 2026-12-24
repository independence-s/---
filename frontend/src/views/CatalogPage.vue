<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { api, ApiError, errorMessage, json } from '../api'
import { formatPrice, saleLabel, type Canteen, type Menu, type Stall } from '../catalog'
import type { OrderDetail } from '../orders'
import { user } from '../session'

const canteens = ref<Canteen[]>([])
const stalls = ref<Stall[]>([])
const canteenId = ref<number | null>(null)
const stallId = ref<number | null>(null)
const menu = ref<Menu | null>(null)
const loading = ref(false)
const errorText = ref('')
let activeRequest: AbortController | undefined
const router = useRouter()
const quantities = ref<Record<number, number>>({})
const submitting = ref(false)
const orderError = ref('')
let lastSubmission: { signature: string; requestId: string } | undefined
const cart = computed(() => (menu.value?.dishes ?? [])
  .filter(dish => dish.saleStatus === 'AVAILABLE' && quantities.value[dish.id])
  .map(dish => ({ dishId: dish.id, quantity: quantities.value[dish.id], expectedPrice: dish.price })))
const total = computed(() => cart.value.reduce(
  (sum, item) => sum + Math.round(item.expectedPrice * 100) * item.quantity, 0,
) / 100)

function clearCart() {
  quantities.value = {}
  lastSubmission = undefined
  orderError.value = ''
}

function adjust(dishId: number, change: number) {
  orderError.value = ''
  const quantity = (quantities.value[dishId] ?? 0) + change
  if (quantity > 0) quantities.value[dishId] = quantity
  else delete quantities.value[dishId]
}

async function submitOrder() {
  if (!menu.value?.stall.acceptingOrders || !cart.value.length || submitting.value) return
  const details = { stallId: menu.value.stall.id, items: cart.value }
  const signature = JSON.stringify(details)
  if (lastSubmission?.signature !== signature) {
    lastSubmission = { signature, requestId: crypto.randomUUID() }
  }
  orderError.value = ''
  submitting.value = true
  try {
    const result = await api<OrderDetail>('/orders', json('POST', {
      ...details, requestId: lastSubmission.requestId,
    }))
    clearCart()
    await router.push({ name: 'orders', query: { order: result.order.id } })
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) {
      await selectStall(details.stallId)
      if (menu.value) {
        const stillAvailable = new Set(menu.value.dishes
          .filter(dish => dish.saleStatus === 'AVAILABLE').map(dish => dish.id))
        for (const id of Object.keys(quantities.value)) {
          if (!stillAvailable.has(Number(id))) delete quantities.value[Number(id)]
        }
      }
    }
    orderError.value = errorMessage(error, '无法确认提交结果，请重试或查看我的订单。')
  } finally {
    submitting.value = false
  }
}

function startRequest() {
  activeRequest?.abort()
  activeRequest = new AbortController()
  loading.value = true
  errorText.value = ''
  return activeRequest.signal
}

function complete(signal: AbortSignal) {
  if (!signal.aborted) loading.value = false
}

async function loadCanteens() {
  const signal = startRequest()
  try {
    const result = await api<Canteen[]>('/catalog/canteens', { signal })
    if (signal.aborted) return
    canteens.value = result
    if (result[0]) await selectCanteen(result[0].id)
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '食堂列表加载失败。')
  } finally {
    complete(signal)
  }
}

async function selectCanteen(id: number) {
  const signal = startRequest()
  if (canteenId.value !== id) clearCart()
  canteenId.value = id
  stallId.value = null
  stalls.value = []
  menu.value = null
  try {
    const result = await api<Stall[]>(`/catalog/canteens/${id}/stalls`, { signal })
    if (signal.aborted) return
    stalls.value = result
    if (result[0]) await selectStall(result[0].id)
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '窗口列表加载失败。')
  } finally {
    complete(signal)
  }
}

async function selectStall(id: number) {
  const signal = startRequest()
  if (stallId.value !== null && stallId.value !== id) clearCart()
  stallId.value = id
  menu.value = null
  try {
    const result = await api<Menu>(`/catalog/stalls/${id}/menu`, { signal })
    if (!signal.aborted) menu.value = result
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '菜单加载失败。')
  } finally {
    complete(signal)
  }
}

function retry() {
  if (stallId.value !== null) void selectStall(stallId.value)
  else if (canteenId.value !== null) void selectCanteen(canteenId.value)
  else void loadCanteens()
}

onMounted(loadCanteens)
onUnmounted(() => activeRequest?.abort())
</script>

<template>
  <h1>食堂菜单</h1>
  <div class="catalog-grid">
    <aside class="panel selectors" aria-label="食堂和窗口">
      <label class="field">
        <span>食堂</span>
        <select
          :value="canteenId"
          :disabled="!canteens.length || submitting"
          @change="selectCanteen(Number(($event.target as HTMLSelectElement).value))"
        >
          <option v-if="!canteens.length" :value="null">暂无食堂</option>
          <option v-for="canteen in canteens" :key="canteen.id" :value="canteen.id">{{ canteen.name }}</option>
        </select>
      </label>

      <section aria-labelledby="stalls-heading">
        <h2 id="stalls-heading" class="small-heading">窗口</h2>
        <ul v-if="stalls.length" class="stall-list">
          <li v-for="stall in stalls" :key="stall.id">
            <button
              class="stall-button"
              type="button"
              :aria-pressed="stall.id === stallId"
              :disabled="submitting"
              @click="selectStall(stall.id)"
            >
              {{ stall.name }}
            </button>
          </li>
        </ul>
        <p v-else class="muted">暂无窗口</p>
      </section>
    </aside>

    <section class="panel menu" aria-label="窗口菜单" :aria-busy="loading">
      <p v-if="loading" role="status" class="muted">加载中…</p>
      <div v-else-if="errorText" class="feedback">
        <p role="alert" class="alert">{{ errorText }}</p>
        <button class="secondary" type="button" @click="retry">重试</button>
      </div>
      <template v-else-if="menu">
        <div class="section-heading">
          <h2>{{ menu.stall.name }}</h2>
          <span class="tag" :class="{ mutedTag: !menu.stall.acceptingOrders }">
            {{ menu.stall.acceptingOrders ? '可接单' : '暂停接单' }}
          </span>
        </div>
        <ul v-if="menu.dishes.length" class="dish-list">
          <li v-for="dish in menu.dishes" :key="dish.id" class="dish-row">
            <span class="dish-name">{{ dish.name }}</span>
            <span v-if="dish.saleStatus !== 'AVAILABLE'" class="tag mutedTag">{{ saleLabel[dish.saleStatus] }}</span>
            <span class="price">{{ formatPrice(dish.price) }}</span>
            <div
              v-if="user?.role === 'DINER' && menu.stall.acceptingOrders && dish.saleStatus === 'AVAILABLE'"
              class="quantity-stepper"
            >
              <button
                class="secondary" type="button" :aria-label="`减少${dish.name}`"
                :disabled="submitting || !quantities[dish.id]" @click="adjust(dish.id, -1)"
              >−</button>
              <span>{{ quantities[dish.id] ?? 0 }}</span>
              <button
                class="secondary" type="button" :aria-label="`添加${dish.name}`"
                :disabled="submitting" @click="adjust(dish.id, 1)"
              >+</button>
            </div>
          </li>
        </ul>
        <p v-else class="muted">此窗口暂无上架菜品。</p>
        <p v-if="orderError" class="alert" role="alert">{{ orderError }}</p>
        <div v-if="user?.role === 'DINER' && cart.length" class="order-total">
          <span>合计 <strong class="price">{{ formatPrice(total) }}</strong></span>
          <button class="primary" type="button" :disabled="submitting || !menu.stall.acceptingOrders" @click="submitOrder">
            {{ submitting ? '提交中…' : '提交订单' }}
          </button>
        </div>
        <RouterLink v-else-if="!user && menu.stall.acceptingOrders && menu.dishes.length" to="/login">
          登录后下单
        </RouterLink>
      </template>
      <p v-else class="muted">当前没有可查看的窗口菜单。</p>
    </section>
  </div>
</template>
