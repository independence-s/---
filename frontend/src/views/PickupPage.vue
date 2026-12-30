<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishEmoji, formatPrice } from '../catalog'
import { formatPickupNumber, orderLabel, type Order, type OrderDetail, type OrderStatus } from '../orders'
import OrderPaymentSummary from '../components/OrderPaymentSummary.vue'

const route = useRoute()
const pickupNumber = ref('')
const detail = ref<OrderDetail | null>(null)
const checkedOrderPage = ref(false)
const loading = ref(false)
const confirming = ref(false)
const errorText = ref('')
const successText = ref('')
let lookupController: AbortController | undefined

function statusClass(status: OrderStatus) {
  return `status-${status.toLowerCase()}`
}

function clearLookup() {
  detail.value = null
  checkedOrderPage.value = false
  errorText.value = ''
  successText.value = ''
}

async function loadReadyOrder(path: string) {
  lookupController?.abort()
  lookupController = new AbortController()
  const signal = lookupController.signal
  clearLookup()
  loading.value = true
  try {
    const order = await api<OrderDetail>(path, { signal })
    if (signal.aborted) return
    if (order.order.status !== 'READY') {
      errorText.value = '这笔订单当前不在待取餐状态。'
      return
    }
    detail.value = order
  } catch (error) {
    if (!signal.aborted) errorText.value = errorMessage(error, '查询取餐号失败，请重试。')
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

async function lookup() {
  if (loading.value || confirming.value) return
  const value = pickupNumber.value.trim()
  const number = Number(value)
  if (!/^[0-9]{1,10}$/.test(value) || number < 1 || number > 2147483647) {
    clearLookup()
    errorText.value = '请输入有效的取餐号，如 001。'
    return
  }
  await loadReadyOrder(`/staff/pickup-numbers/${number}`)
}

watch(() => route.query.order, (order) => {
  if (typeof order === 'string' && /^[1-9][0-9]*$/.test(order)) {
    void loadReadyOrder(`/staff/orders/${order}`)
  } else {
    lookupController?.abort()
    loading.value = false
    clearLookup()
  }
}, { immediate: true })

onBeforeUnmount(() => lookupController?.abort())

async function confirmDelivery() {
  const order = detail.value?.order
  if (!order || !checkedOrderPage.value || loading.value || confirming.value) return
  confirming.value = true
  errorText.value = ''
  successText.value = ''
  try {
    const verification = order.pickupNumber === null
      ? { pickupCode: order.pickupCode }
      : { pickupNumber: order.pickupNumber, pickupBizDate: order.pickupBizDate, orderPageChecked: true }
    const updated = await api<Order>(
      `/staff/orders/${order.id}/confirm-pickup`, json('POST', verification),
    )
    clearLookup()
    successText.value = `订单 #${updated.id} 已确认交付。`
    pickupNumber.value = ''
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 409)) clearLookup()
    errorText.value = errorMessage(error, '确认交付失败，请重试。')
  } finally {
    confirming.value = false
  }
}
</script>

<template>
  <section class="pickup-hero">
    <p class="eyebrow">PICKUP CHECK · 取餐核验</p>
    <h1>取餐核验</h1>
    <p class="subheading">按今日取餐号查询，核对师生的订单页后确认交付。跨天订单可从「商家订单」进入核验。</p>
    <form class="pickup-form" @submit.prevent="lookup">
      <el-input
        v-model="pickupNumber"
        class="pickup-code-input"
        maxlength="10"
        inputmode="numeric"
        placeholder="例如 001"
        aria-label="今日取餐号"
        :disabled="loading || confirming"
        @input="clearLookup"
      >
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-button type="primary" size="large" round :loading="loading" :disabled="confirming" native-type="submit">
        {{ loading ? '查询中…' : '查询取餐号' }}
      </el-button>
    </form>
  </section>

  <el-alert v-if="errorText" class="notice" :title="errorText" type="error" show-icon :closable="false" />
  <el-alert v-if="successText" class="notice" :title="successText" type="success" show-icon :closable="false" />

  <section v-if="detail" class="panel pickup-result" aria-label="取餐订单">
    <div class="detail-top">
      <div>
        <p class="eyebrow">ORDER DETAIL</p>
        <h2>订单 #{{ detail.order.id }}</h2>
        <p v-if="detail.order.pickupNumber !== null" class="subheading">
          取餐号 {{ formatPickupNumber(detail.order.pickupNumber) }} · {{ detail.order.pickupBizDate }}
        </p>
        <p v-else class="subheading">旧版取餐码 {{ detail.order.pickupCode }}</p>
      </div>
      <span class="status-chip" :class="statusClass(detail.order.status)">{{ orderLabel[detail.order.status] }}</span>
    </div>
    <p class="muted">{{ detail.order.canteenName }} · {{ detail.order.floorNumber }} 楼 · {{ detail.order.stallName }}</p>

    <ul class="detail-lines">
      <li v-for="item in detail.items" :key="item.dishId" class="detail-line">
        <span class="detail-line__emoji" aria-hidden="true">{{ dishEmoji(item.dishName) }}</span>
        <span class="detail-line__name">{{ item.dishName }}</span>
        <span class="detail-line__qty">×{{ item.quantity }}</span>
        <span class="detail-line__price">{{ formatPrice(item.unitPrice) }}</span>
      </li>
    </ul>
    <OrderPaymentSummary :order="detail.order" />
    <div class="pickup-actions">
      <el-checkbox v-model="checkedOrderPage" :disabled="confirming">已核对学生订单页上的订单号和菜品</el-checkbox>
      <el-button type="primary" round :loading="confirming" :disabled="loading || !checkedOrderPage" @click="confirmDelivery">
        确认交付
      </el-button>
    </div>
  </section>
</template>
