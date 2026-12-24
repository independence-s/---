<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ArrowRight, Minus, Plus, Search } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishEmoji, dishTone, formatPrice, saleLabel, type Canteen, type Menu, type Stall } from '../catalog'
import type { OrderDetail } from '../orders'
import { user } from '../session'

const canteens = ref<Canteen[]>([])
const stalls = ref<Stall[]>([])
const canteenId = ref<number | null>(null)
const stallId = ref<number | null>(null)
const menu = ref<Menu | null>(null)
const loading = ref(false)
const errorText = ref('')
const keyword = ref('')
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
const cartCount = computed(() => cart.value.reduce((sum, item) => sum + item.quantity, 0))
const filteredDishes = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  const dishes = menu.value?.dishes ?? []
  return term ? dishes.filter(dish => dish.name.toLowerCase().includes(term)) : dishes
})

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
  keyword.value = ''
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
  <section class="page-heading catalog-heading">
    <div>
      <p class="eyebrow">TODAY'S MENU · 今日菜单</p>
      <h1>今天，想吃点<span class="accent">什么</span>？</h1>
      <p class="subheading">提前下单，到点自取——把排队的时间留给生活。</p>
    </div>
    <div class="hero-ribbon" aria-hidden="true">
      <span class="hero-ribbon__emoji">🍱</span>
      <div>
        <strong>{{ menu?.stall.name ?? '选一个窗口' }}</strong>
        <span>{{ menu ? `${menu.dishes.length} 道菜品` : '试试左侧窗口' }}</span>
      </div>
    </div>
  </section>

  <div class="catalog-layout">
    <aside class="catalog-side" aria-label="食堂和窗口">
      <div class="panel side-card">
        <p class="mini-label">选择食堂</p>
        <el-select
          v-model="canteenId"
          :disabled="!canteens.length || submitting"
          placeholder="请选择食堂"
          @change="selectCanteen(Number($event))"
        >
          <el-option v-for="canteen in canteens" :key="canteen.id" :label="canteen.name" :value="canteen.id" />
        </el-select>

        <p class="mini-label">选择窗口</p>
        <ul v-if="stalls.length" class="stall-list">
          <li v-for="stall in stalls" :key="stall.id">
            <button
              class="stall-button"
              type="button"
              :aria-pressed="stall.id === stallId"
              :disabled="submitting"
              @click="selectStall(stall.id)"
            >
              <span class="stall-dot" aria-hidden="true"></span>
              <span class="stall-name">{{ stall.name }}</span>
              <span v-if="!stall.acceptingOrders" class="micro-tag">暂停</span>
            </button>
          </li>
        </ul>
        <p v-else class="muted">暂无窗口</p>
      </div>

      <div class="side-note">
        <span aria-hidden="true">🍃</span>
        <p><strong>先点单，到点取。</strong><br>下单后可在「我的订单」查看进度和取餐码。</p>
      </div>
    </aside>

    <section class="panel menu-panel" aria-label="窗口菜单" :aria-busy="loading">
      <div v-if="loading" class="menu-loading">
        <el-skeleton :rows="6" animated />
      </div>
      <div v-else-if="errorText" class="feedback">
        <p role="alert" class="alert">{{ errorText }}</p>
        <el-button round @click="retry">重试</el-button>
      </div>
      <template v-else-if="menu">
        <div class="menu-head">
          <div>
            <p class="eyebrow">WINDOW</p>
            <h2>{{ menu.stall.name }}</h2>
            <p class="menu-head__sub">{{ menu.dishes.length }} 道菜品 · 窗口现做 · 到点自取</p>
          </div>
          <el-tag round :type="menu.stall.acceptingOrders ? 'success' : 'warning'">
            {{ menu.stall.acceptingOrders ? '正在接单' : '暂停接单' }}
          </el-tag>
        </div>

        <div class="menu-toolbar">
          <el-input v-model="keyword" placeholder="搜索菜品，如：鸡腿饭" clearable aria-label="搜索菜品">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
        </div>

        <div v-if="filteredDishes.length" class="dish-grid">
          <article
            v-for="dish in filteredDishes"
            :key="dish.id"
            class="dish-card"
            :class="{ 'is-soldout': dish.saleStatus !== 'AVAILABLE' }"
          >
            <div class="dish-art" :class="`dish-art--${dishTone(dish.id)}`" aria-hidden="true">
              {{ dishEmoji(dish.name) }}
            </div>
            <div class="dish-main">
              <div class="dish-top">
                <h3 class="dish-name">{{ dish.name }}</h3>
                <el-tag v-if="dish.saleStatus !== 'AVAILABLE'" size="small" type="warning" round>
                  {{ saleLabel[dish.saleStatus] }}
                </el-tag>
              </div>
              <p class="dish-desc">{{ dish.saleStatus === 'AVAILABLE' ? '窗口现做 · 到点自取' : '暂时无法供应' }}</p>
              <div class="dish-bottom">
                <span class="dish-price"><small>¥</small>{{ formatPrice(dish.price).replace('¥', '') }}</span>
                <div
                  v-if="user?.role === 'DINER' && menu.stall.acceptingOrders && dish.saleStatus === 'AVAILABLE'"
                  class="quantity-stepper"
                >
                  <el-button circle size="small" :aria-label="`减少${dish.name}`" :disabled="submitting || !quantities[dish.id]" @click="adjust(dish.id, -1)">
                    <el-icon><Minus /></el-icon>
                  </el-button>
                  <span class="quantity-value">{{ quantities[dish.id] ?? 0 }}</span>
                  <el-button circle size="small" :aria-label="`添加${dish.name}`" :disabled="submitting" @click="adjust(dish.id, 1)">
                    <el-icon><Plus /></el-icon>
                  </el-button>
                </div>
              </div>
            </div>
          </article>
        </div>
        <el-empty v-else class="menu-empty" description="没有找到这道菜" />

        <p v-if="orderError" class="alert" role="alert">{{ orderError }}</p>

        <div v-if="user?.role === 'DINER' && cart.length" class="cart-bar">
          <span class="cart-count">{{ cartCount }}</span>
          <span class="cart-amount">已选 {{ cartCount }} 件 · 合计</span>
          <strong class="cart-total">{{ formatPrice(total) }}</strong>
          <el-button
            class="cart-submit"
            type="primary"
            round
            :disabled="submitting || !menu.stall.acceptingOrders"
            @click="submitOrder"
          >
            {{ submitting ? '提交中…' : '提交订单' }}
            <el-icon class="el-icon--right"><ArrowRight /></el-icon>
          </el-button>
        </div>
        <RouterLink v-else-if="!user && menu.stall.acceptingOrders && menu.dishes.length" class="login-cta" to="/login">
          登录后下单 <el-icon><ArrowRight /></el-icon>
        </RouterLink>
      </template>
      <el-empty v-else description="当前没有可查看的窗口菜单" />
    </section>
  </div>
</template>
