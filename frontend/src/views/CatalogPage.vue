<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, Location, Minus, Plus, Search, Shop, ShoppingBag } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishPhoto, formatPrice, saleLabel, type Canteen, type Menu, type Stall } from '../catalog'
import type { OrderDetail, PaymentMethod } from '../orders'
import CheckoutDialog from '../components/CheckoutDialog.vue'
import { user } from '../session'
import { useStallStatus } from '../useStallStatus'
import defaultPhoto from '../assets/canteen-lunch.jpg'
import zhongyuanPhoto from '../assets/zhongyuan.jpg'
import xiyuanPhoto from '../assets/xiyuan.jpg'
import dongyuanPhoto from '../assets/dongyuan.jpg'

const canteenPhotos = new Map([
  ['中苑老食堂', zhongyuanPhoto],
  ['西苑老食堂', xiyuanPhoto],
  ['东苑新食堂', dongyuanPhoto],
])

const canteens = ref<Canteen[]>([])
const stalls = ref<Stall[]>([])
const { waitingLabel, isAcceptingOrders } = useStallStatus(() => stalls.value)
const canteenId = ref<number | null>(null)
const floorNumber = ref(1)
const floors = computed(() => {
  const levels = new Set([1, 2, ...stalls.value.map(shop => shop.floorNumber)])
  return [...levels].sort((a, b) => a - b)
})
const merchants = computed(() => stalls.value.filter(shop => shop.floorNumber === floorNumber.value))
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
const checkoutOpen = ref(false)
const paymentMethod = ref<PaymentMethod>('SIMULATED')
const basket = ref<HTMLElement | null>(null)
const activeCanteen = computed(() => canteens.value.find(canteen => canteen.id === canteenId.value))
const showBasketPanel = computed(() => !user.value || user.value.role === 'DINER')
let lastSubmission: { signature: string; requestId: string } | undefined
const cart = computed(() => (menu.value?.dishes ?? [])
  .filter(dish => dish.saleStatus === 'AVAILABLE' && quantities.value[dish.id])
  .map(dish => ({
    dishId: dish.id,
    name: dish.name,
    quantity: quantities.value[dish.id],
    expectedPrice: dish.price,
  })))
const total = computed(() => cart.value.reduce(
  (sum, item) => sum + Math.round(item.expectedPrice * 100) * item.quantity, 0,
) / 100)
const cartCount = computed(() => cart.value.reduce((sum, item) => sum + item.quantity, 0))
const acceptingOrders = computed(() => menu.value !== null && isAcceptingOrders(menu.value.stall.id))
const canCheckout = computed(() => user.value?.role === 'DINER' && acceptingOrders.value
  && cart.value.length > 0 && !submitting.value)
const filteredDishes = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  const dishes = menu.value?.dishes ?? []
  return term ? dishes.filter(dish => dish.name.toLowerCase().includes(term)) : dishes
})

function clearCart() {
  quantities.value = {}
  lastSubmission = undefined
  orderError.value = ''
  checkoutOpen.value = false
  paymentMethod.value = 'SIMULATED'
}

function adjust(dishId: number, change: number) {
  orderError.value = ''
  const quantity = (quantities.value[dishId] ?? 0) + change
  if (quantity > 0) quantities.value[dishId] = quantity
  else delete quantities.value[dishId]
}

function limitCart(dishes: Menu['dishes']) {
  const remaining: Record<number, number> = {}
  for (const dish of dishes) {
    const quantity = Math.min(quantities.value[dish.id] ?? 0, dish.stock ?? Infinity)
    if (dish.saleStatus === 'AVAILABLE' && quantity > 0) remaining[dish.id] = quantity
  }
  quantities.value = remaining
}

async function submitOrder() {
  if (!menu.value || !canCheckout.value) return
  const details = {
    stallId: menu.value.stall.id,
    items: cart.value.map(({ dishId, quantity, expectedPrice }) => ({ dishId, quantity, expectedPrice })),
  }
  const signature = JSON.stringify(details)
  if (lastSubmission?.signature !== signature) {
    lastSubmission = { signature, requestId: crypto.randomUUID() }
  }
  orderError.value = ''
  submitting.value = true
  try {
    const result = await api<OrderDetail>('/orders', json('POST', {
      ...details, requestId: lastSubmission.requestId, paymentMethod: paymentMethod.value,
    }))
    clearCart()
    ElMessage.success(result.order.paymentMethod === 'SIMULATED' ? '模拟支付成功，订单已提交。' : '订单已提交。')
    await router.push({ name: 'orders', query: { order: result.order.id } })
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) {
      await selectStall(details.stallId)
      if (menu.value) limitCart(menu.value.dishes)
    }
    orderError.value = errorMessage(error, '无法确认提交结果，请重试或查看我的订单。')
  } finally {
    submitting.value = false
  }
}

function showBasket() {
  basket.value?.focus({ preventScroll: true })
  basket.value?.scrollIntoView({ block: 'start' })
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
  floorNumber.value = 1
  stallId.value = null
  stalls.value = []
  menu.value = null
  try {
    const result = await api<Stall[]>(`/catalog/canteens/${id}/stalls`, { signal })
    if (signal.aborted) return
    stalls.value = result
    if (result.length) await selectFloor(result[0].floorNumber)
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '商家列表加载失败。')
  } finally {
    complete(signal)
  }
}

async function selectFloor(level: number) {
  activeRequest?.abort()
  clearCart()
  floorNumber.value = level
  stallId.value = null
  menu.value = null
  errorText.value = ''
  loading.value = false
  const first = merchants.value[0]
  if (first) await selectStall(first.id)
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

watch(stallId, (id, _, onCleanup) => {
  if (id === null) return
  const controller = new AbortController()
  const { signal } = controller
  let refreshing = false

  async function refreshMenu() {
    if (document.hidden || loading.value || submitting.value || refreshing || !menu.value) return
    refreshing = true
    try {
      const latest = await api<Menu>(`/catalog/stalls/${id}/menu`, { signal })
      if (signal.aborted || loading.value || submitting.value) return
      const previousCart = JSON.stringify(cart.value)
      limitCart(latest.dishes)
      menu.value = latest
      if (previousCart !== JSON.stringify(cart.value)) orderError.value = '菜品余量或价格已变化，请核对餐篮。'
    } catch {
      // Keep the last displayed menu until the next refresh succeeds.
    } finally {
      refreshing = false
    }
  }

  const timer = window.setInterval(refreshMenu, 3_000)
  document.addEventListener('visibilitychange', refreshMenu)
  onCleanup(() => {
    controller.abort()
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', refreshMenu)
  })
})

onMounted(loadCanteens)
onUnmounted(() => activeRequest?.abort())
</script>

<template>
  <section class="canteen-catalog" :class="{ 'has-mobile-basket': user?.role === 'DINER' && cart.length }">
    <header class="menu-hero">
      <img
        v-if="activeCanteen"
        class="menu-hero-photo"
        :src="canteenPhotos.get(activeCanteen.name) ?? defaultPhoto"
        alt=""
        fetchpriority="high"
      >
      <div class="menu-hero-copy">
        <p class="hero-location">
          <el-icon aria-hidden="true"><Location /></el-icon>
          {{ activeCanteen?.name ?? '信大食堂' }} · {{ floorNumber }} 楼
        </p>
        <h1>今天吃什么？</h1>
        <p>线上订餐，按号取餐。</p>
        <a class="hero-action" href="#canteen-menu">
          查看菜单 <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </a>
      </div>
    </header>

    <section id="canteen-menu" class="menu-workspace" aria-labelledby="menu-title">
      <div class="menu-section-head">
        <h2 id="menu-title">选店点餐</h2>
        <RouterLink v-if="user?.role === 'DINER' && menu" class="ghost-button"
          :to="{ name: 'wishes', query: { canteen: menu.stall.canteenId, stall: menu.stall.id } }">
          本店心愿
        </RouterLink>
      </div>
      <div v-if="canteens.length" class="location-controls">
        <label class="canteen-picker">
          <span>食堂</span>
          <el-select
            :model-value="canteenId"
            :disabled="submitting"
            aria-label="选择食堂"
            @change="selectCanteen(Number($event))"
          >
            <el-option v-for="canteen in canteens" :key="canteen.id" :label="canteen.name" :value="canteen.id">
              <span class="canteen-option">
                <img :src="canteenPhotos.get(canteen.name) ?? defaultPhoto" width="38" height="24" alt="" loading="lazy">
                {{ canteen.name }}
              </span>
            </el-option>
          </el-select>
        </label>
        <div class="floor-picker" role="group" aria-label="选择楼层">
          <button
            v-for="level in floors"
            :key="level"
            type="button"
            :aria-pressed="level === floorNumber"
            :disabled="submitting || !stalls.length"
            @click="level !== floorNumber && selectFloor(level)"
          >{{ level }} 楼</button>
        </div>
      </div>

      <ul v-if="merchants.length" class="window-list" aria-label="选择商家">
        <li v-for="stall in merchants" :key="stall.id">
          <button
            class="window-button"
            type="button"
            :aria-pressed="stall.id === stallId"
            :disabled="submitting"
            @click="stall.id !== stallId && selectStall(stall.id)"
          >
            <el-icon aria-hidden="true"><Shop /></el-icon>
            <span>
              {{ stall.name }}
              <small class="window-waiting">{{ waitingLabel(stall.id) }}{{ isAcceptingOrders(stall.id) ? '' : ' · 暂停接单' }}</small>
            </span>
          </button>
        </li>
      </ul>

      <div class="menu-columns" :class="{ 'menu-columns--with-basket': showBasketPanel && menu }">
        <section class="menu-dishes" aria-label="菜品" :aria-busy="loading">
          <div v-if="loading" class="menu-state">
            <el-skeleton :rows="5" animated />
          </div>
          <div v-else-if="errorText" class="menu-state">
            <p class="alert" role="alert">{{ errorText }}</p>
            <el-button @click="retry">重试</el-button>
          </div>
          <template v-else-if="menu">
            <div class="menu-toolbar">
              <div class="menu-title-group">
                <h3>{{ menu.stall.name }}</h3>
                <span v-if="!acceptingOrders" class="sale-badge">暂停接单</span>
              </div>
              <el-input v-model="keyword" placeholder="搜索菜品" clearable aria-label="搜索菜品">
                <template #prefix><el-icon aria-hidden="true"><Search /></el-icon></template>
              </el-input>
            </div>
            <div v-if="filteredDishes.length" class="meal-grid">
              <article
                v-for="dish in filteredDishes"
                :key="dish.id"
                class="meal-card"
              >
                <img v-if="dishPhoto(dish)" :src="dishPhoto(dish)" alt="" loading="lazy"
                     class="meal-image" :class="{ 'meal-image--unavailable': dish.saleStatus !== 'AVAILABLE' }">
                <div class="meal-details">
                  <h4>{{ dish.name }} <small v-if="dish.stock != null && dish.saleStatus === 'AVAILABLE'">剩 {{ dish.stock }} 份</small></h4>
                  <div class="meal-actions">
                    <strong class="meal-price">{{ formatPrice(dish.price) }}</strong>
                    <span v-if="dish.saleStatus !== 'AVAILABLE'" class="sale-badge">{{ saleLabel[dish.saleStatus] }}</span>
                    <div v-else-if="user?.role === 'DINER' && acceptingOrders" class="meal-quantity">
                      <button
                        v-if="quantities[dish.id]"
                        type="button"
                        :aria-label="`减少${dish.name}`"
                        :disabled="submitting"
                        @click="adjust(dish.id, -1)"
                      ><el-icon aria-hidden="true"><Minus /></el-icon></button>
                      <span v-if="quantities[dish.id]">{{ quantities[dish.id] }}</span>
                      <button
                        class="meal-add"
                        type="button"
                        :aria-label="`添加${dish.name}`"
                        :disabled="submitting || (dish.stock != null && (quantities[dish.id] ?? 0) >= dish.stock)"
                        @click="adjust(dish.id, 1)"
                      ><el-icon aria-hidden="true"><Plus /></el-icon></button>
                    </div>
                  </div>
                </div>
              </article>
            </div>
            <el-empty v-else :description="keyword.trim() ? '没有找到相关菜品' : '这家店今日暂无供应菜品'" />
          </template>
          <el-empty v-else :description="activeCanteen ? '本楼层暂无商家' : '暂无食堂'" />
        </section>

        <aside v-if="showBasketPanel && menu" ref="basket" class="meal-basket" aria-labelledby="basket-title" tabindex="-1">
          <div class="basket-heading">
            <span class="basket-icon" aria-hidden="true"><el-icon><ShoppingBag /></el-icon></span>
            <h3 id="basket-title">我的餐篮</h3>
            <span v-if="cartCount" class="basket-count" aria-live="polite">{{ cartCount }} 份</span>
          </div>
          <p class="basket-note">{{ menu.stall.canteenName }} · {{ menu.stall.floorNumber }} 楼 · {{ menu.stall.name }}</p>
          <template v-if="user?.role === 'DINER'">
            <ul v-if="cart.length" class="basket-items">
              <li v-for="item in cart" :key="item.dishId">
                <span>{{ item.name }}</span>
                <span class="basket-qty">×{{ item.quantity }}</span>
                <strong>{{ formatPrice(Math.round(item.expectedPrice * 100) * item.quantity / 100) }}</strong>
              </li>
            </ul>
            <p v-else class="basket-empty">点击「＋」选菜，每单限一家店。</p>
            <p v-if="orderError && !checkoutOpen" class="alert" role="alert">{{ orderError }}</p>
            <div class="basket-total"><span>合计</span><strong>{{ formatPrice(total) }}</strong></div>
            <button
              class="basket-action"
              type="button"
              :disabled="!canCheckout"
              @click="checkoutOpen = true"
            >
              去结算
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </button>
          </template>
          <template v-else>
            <p class="basket-empty">登录后可以加餐、提交订单和查看取餐号。</p>
            <RouterLink class="basket-action" to="/login">
              登录点餐 <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </RouterLink>
          </template>
        </aside>
      </div>
    </section>

    <div v-if="user?.role === 'DINER' && cart.length" class="mobile-basket">
      <span>{{ cartCount }} 份 · <strong>{{ formatPrice(total) }}</strong></span>
      <button type="button" @click="showBasket">
        查看餐篮 <el-icon aria-hidden="true"><ArrowRight /></el-icon>
      </button>
    </div>
    <CheckoutDialog
      v-model="checkoutOpen"
      v-model:payment-method="paymentMethod"
      :stall-name="menu?.stall.name ?? ''"
      :items="cart"
      :total="total"
      :submitting="submitting"
      :can-submit="canCheckout"
      :error-text="orderError || (!acceptingOrders ? '商家已暂停接单。' : '')"
      @confirm="submitOrder"
    />
  </section>
</template>

<style scoped>
.canteen-catalog {
  --menu-red: #8c3028;
  --menu-dark: #66231e;
  --menu-tint: #f7eae5;
  --menu-text: #251c17;
  --menu-muted: #6e625a;
  --menu-line: #e8e1da;
  --brand: var(--menu-red);
  color: var(--menu-text);
}
.canteen-catalog :focus-visible { outline-color: var(--menu-red); }

.menu-hero {
  display: grid;
  position: relative;
  min-height: 18rem;
  overflow: hidden;
  isolation: isolate;
  border-radius: 1.1rem;
  background: var(--menu-dark);
  color: #fffaf1;
  align-items: center;
}
.menu-hero-photo, .menu-hero::before {
  position: absolute;
  inset: 0 0 0 44%;
}
.menu-hero-photo {
  width: 56%;
  height: 100%;
  object-fit: cover;
  object-position: center 51%;
  z-index: -2;
}
.menu-hero::before {
  z-index: -1;
  background: linear-gradient(90deg, var(--menu-dark), transparent 32%);
  content: '';
}
.menu-hero-copy { padding: clamp(1.55rem, 4vw, 3.6rem); }
.hero-location {
  display: flex;
  align-items: center;
  gap: .35rem;
  color: #f6d5ae;
  font-size: .85rem;
  font-weight: 650;
}
.menu-hero h1 {
  margin: .55rem 0;
  font-size: clamp(2.35rem, 5vw, 4rem);
  font-weight: 850;
  letter-spacing: -.065em;
  line-height: 1.15;
}
.menu-hero h1 + p { color: #fff1e2; font-size: .95rem; }
.hero-action {
  display: inline-flex;
  align-items: center;
  gap: .55rem;
  min-height: 2.5rem;
  margin-top: 1.35rem;
  padding: .45rem .85rem;
  border-radius: .45rem;
  background: #fff5e6;
  color: var(--menu-dark);
  font-size: .86rem;
  font-weight: 750;
  text-decoration: none;
}
.hero-action:hover { background: #f4dbb8; }

.menu-workspace { margin-top: clamp(1.45rem, 3vw, 2.4rem); scroll-margin-top: 6rem; }
.menu-section-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: .75rem; }
.menu-section-head h2 { font-size: clamp(1.45rem, 2.7vw, 1.9rem); }
.location-controls { display: flex; flex-wrap: wrap; align-items: center; gap: .75rem 1.25rem; margin: 1rem 0; }
.floor-picker { display: flex; flex-wrap: wrap; gap: .25rem; }
.floor-picker button {
  border: 0;
  border-radius: .45rem;
  padding: .55rem 1rem;
  background: transparent;
  color: var(--menu-muted);
  font-size: .9rem;
  font-weight: 650;
}
.floor-picker button:hover { background: var(--menu-tint); }
.floor-picker button[aria-pressed='true'] { background: var(--menu-red); color: white; }
.canteen-picker { display: flex; align-items: center; gap: .5rem; color: var(--menu-muted); font-size: .86rem; }
.canteen-picker .el-select { width: min(12rem, 57vw); }
.canteen-option { display: flex; align-items: center; gap: .6rem; }
.canteen-option img { border-radius: .25rem; object-fit: cover; }
.window-list { display: flex; flex-wrap: wrap; gap: .55rem; margin: .85rem 0 1.35rem; padding: 0; list-style: none; }
.window-button {
  display: flex;
  min-height: 2.7rem;
  align-items: center;
  gap: .45rem;
  border: 1px solid var(--menu-line);
  border-radius: .52rem;
  padding: .5rem .75rem;
  color: var(--menu-muted);
  background: #fff;
  font-size: .88rem;
  font-weight: 650;
  text-align: left;
}
.window-button:hover, .window-button[aria-pressed='true'] {
  border-color: #c78f82;
  background: var(--menu-tint);
  color: var(--menu-dark);
}
.window-button > span { overflow-wrap: anywhere; }
.window-waiting { display: block; margin-top: .18rem; font-size: .77rem; font-weight: 500; font-variant-numeric: tabular-nums; }

.menu-columns { display: grid; gap: clamp(1.1rem, 3vw, 2rem); align-items: start; }
.menu-columns--with-basket { grid-template-columns: minmax(0, 1fr) minmax(15rem, 19rem); }
.menu-dishes { min-width: 0; }
.menu-state { padding: 1.1rem; border: 1px solid var(--menu-line); border-radius: .8rem; background: #fff; }
.menu-toolbar { display: flex; align-items: center; justify-content: space-between; gap: .75rem; margin-bottom: .9rem; }
.menu-title-group { display: flex; flex-wrap: wrap; align-items: center; gap: .4rem .6rem; }
.menu-title-group h3 { font-size: 1.13rem; overflow-wrap: anywhere; }
.menu-toolbar .el-input { width: min(15rem, 45%); }

.meal-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: .9rem; }
.meal-card { min-width: 0; overflow: hidden; border: 1px solid var(--menu-line); border-radius: .8rem; background: #fff; }
.meal-grid:has(.meal-image) { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.meal-card { display: grid; align-content: center; }
.meal-image {
  display: block;
  width: 100%;
  object-fit: cover;
  aspect-ratio: 1.58;
  background: #efe8dd;
}
.meal-image--unavailable { filter: saturate(.48); }
.meal-details small { color: var(--muted); font-size: .78rem; font-weight: 400; white-space: nowrap; }
.meal-quantity button:disabled { opacity: .45; cursor: not-allowed; }
.meal-details { display: grid; gap: .4rem; padding: .85rem; }
.meal-details h4 { margin: 0; font-size: 1rem; overflow-wrap: anywhere; }
.meal-actions { display: flex; min-height: 2rem; align-items: center; justify-content: space-between; gap: .3rem; }
.meal-price { color: var(--menu-red); font-size: 1.15rem; font-variant-numeric: tabular-nums; white-space: nowrap; }
.sale-badge { padding: .18rem .4rem; border-radius: .25rem; background: #eee8e0; color: #665849; font-size: .73rem; white-space: nowrap; }
.meal-quantity { display: flex; align-items: center; gap: .18rem; font-size: .84rem; font-variant-numeric: tabular-nums; }
.meal-quantity button {
  display: grid;
  width: 2rem;
  height: 2rem;
  place-items: center;
  padding: 0;
  border: 1px solid #e1d2ca;
  border-radius: 50%;
  background: #fff;
  color: var(--menu-red);
}
.meal-quantity button:hover { border-color: var(--menu-red); }
.meal-quantity .meal-add { border-color: transparent; background: var(--menu-red); color: #fff; }
.meal-quantity .meal-add:hover { background: var(--menu-dark); }

.meal-basket {
  position: sticky;
  top: 5.7rem;
  display: grid;
  gap: .85rem;
  padding: 1.15rem;
  scroll-margin-top: 6rem;
  border: 1px solid var(--menu-line);
  border-radius: .8rem;
  background: #fff;
}
.basket-heading { display: flex; align-items: center; gap: .55rem; }
.basket-heading h3 { font-size: 1.13rem; }
.basket-icon { display: grid; width: 2.2rem; height: 2.2rem; place-items: center; border-radius: .45rem; background: var(--menu-tint); color: var(--menu-red); }
.basket-count { margin-left: auto; color: var(--menu-muted); font-size: .8rem; }
.basket-empty { color: var(--menu-muted); font-size: .88rem; line-height: 1.65; }
.basket-items { display: grid; gap: .55rem; margin: 0; padding: 0; list-style: none; }
.basket-items li { display: grid; grid-template-columns: minmax(0, 1fr) auto auto; align-items: baseline; gap: .45rem; font-size: .84rem; }
.basket-items li > span:first-child { overflow-wrap: anywhere; }
.basket-qty { color: var(--menu-muted); }
.basket-items strong { font-variant-numeric: tabular-nums; }
.basket-total { display: flex; align-items: center; justify-content: space-between; padding-top: .7rem; border-top: 1px solid var(--menu-line); }
.basket-total span, .basket-note { color: var(--menu-muted); font-size: .8rem; }
.basket-total strong { color: var(--menu-red); font-size: 1.45rem; font-variant-numeric: tabular-nums; }
.basket-action {
  display: flex;
  min-height: 2.65rem;
  align-items: center;
  justify-content: center;
  gap: .4rem;
  border: 0;
  border-radius: .5rem;
  background: var(--menu-red);
  color: #fff;
  font-size: .9rem;
  font-weight: 750;
  text-decoration: none;
}
.basket-action:not(:disabled):hover { background: var(--menu-dark); }
.basket-action:disabled { background: #ece6e1; color: #71665f; opacity: 1; }
.basket-note { text-align: center; }
.mobile-basket { display: none; }

@media (max-width: 1000px) {
  .menu-columns--with-basket { grid-template-columns: minmax(0, 1fr) minmax(14rem, 16rem); }
  .meal-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .menu-hero { min-height: 13.5rem; }
  .menu-hero-photo { inset: 0; width: 100%; object-position: 61% center; }
  .menu-hero::before {
    inset: 0;
    background: linear-gradient(90deg, #66231e 12%, rgba(102, 35, 30, .88) 37%, rgba(63, 23, 18, .24));
  }
  .menu-workspace, .meal-basket { scroll-margin-top: 7.5rem; }
  .menu-columns--with-basket { grid-template-columns: minmax(0, 1fr); }
  .meal-basket { position: static; }
  .has-mobile-basket { padding-bottom: 2.5rem; }
  .mobile-basket {
    display: flex;
    position: fixed;
    inset: auto 0 0;
    z-index: 20;
    align-items: center;
    justify-content: space-between;
    gap: .65rem;
    padding: .6rem 1rem calc(.6rem + env(safe-area-inset-bottom));
    border-top: 1px solid var(--menu-line);
    background: #fff;
  }
  .mobile-basket button {
    display: flex;
    align-items: center;
    gap: .4rem;
    padding: .65rem .85rem;
    border: 0;
    border-radius: .5rem;
    background: var(--menu-red);
    color: #fff;
    font-weight: 700;
  }
}
@media (max-width: 450px) {
  .meal-grid { gap: .5rem; }
  .meal-details { padding: .6rem; }
  .meal-price { font-size: 1rem; }
  .meal-quantity button { width: 1.65rem; height: 1.65rem; }
}
</style>
