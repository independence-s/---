<script setup lang="ts">
import { ref } from 'vue'
import { api, ApiError, errorMessage, json } from '../api'
import { formatPrice } from '../catalog'
import { orderLabel, type Order, type OrderDetail } from '../orders'

const code = ref('')
const detail = ref<OrderDetail | null>(null)
const loading = ref(false)
const confirming = ref(false)
const errorText = ref('')
const successText = ref('')

function clearLookup() {
  detail.value = null
  errorText.value = ''
  successText.value = ''
}

async function lookup() {
  const value = code.value.trim()
  if (!value || loading.value || confirming.value) return
  clearLookup()
  loading.value = true
  try {
    detail.value = await api<OrderDetail>(`/staff/pickup-codes/${encodeURIComponent(value)}`)
  } catch (error) {
    detail.value = null
    errorText.value = errorMessage(error, '取餐码查询失败，请重试。')
  } finally {
    loading.value = false
  }
}

async function confirmDelivery() {
  const order = detail.value?.order
  if (!order?.pickupCode || order.pickupCode !== code.value.trim() || loading.value || confirming.value) return
  confirming.value = true
  errorText.value = ''
  successText.value = ''
  try {
    const updated = await api<Order>(
      `/staff/orders/${order.id}/confirm-pickup`, json('POST', { pickupCode: order.pickupCode }),
    )
    successText.value = `订单 #${updated.id} 已确认交付。`
    detail.value = null
    code.value = ''
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 409)) detail.value = null
    errorText.value = errorMessage(error, '确认交付失败，请重试。')
  } finally {
    confirming.value = false
  }
}
</script>

<template>
  <h1>取餐核验</h1>
  <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
  <p v-if="successText" class="success" role="status">{{ successText }}</p>
  <section class="panel">
    <form class="form" @submit.prevent="lookup">
      <label class="field">
        <span>取餐码</span>
        <input
          v-model="code"
          maxlength="6"
          inputmode="numeric"
          pattern="[0-9]{6}"
          required
          :disabled="loading || confirming"
          @input="clearLookup"
        >
      </label>
      <button class="primary" type="submit" :disabled="loading || confirming">
        {{ loading ? '查询中…' : '查询取餐码' }}
      </button>
    </form>
  </section>

  <section v-if="detail" class="panel menu" aria-label="取餐订单">
    <div class="section-heading">
      <h2>订单 #{{ detail.order.id }}</h2>
      <span class="tag">{{ orderLabel[detail.order.status] }}</span>
    </div>
    <p class="muted">{{ detail.order.stallName }}</p>
    <ul class="dish-list">
      <li v-for="item in detail.items" :key="item.dishId" class="dish-row">
        <span class="dish-name">{{ item.dishName }}</span>
        <span>{{ formatPrice(item.unitPrice) }} × {{ item.quantity }}</span>
      </li>
    </ul>
    <p class="order-total">应付金额 <strong class="price">{{ formatPrice(detail.order.total) }}</strong></p>
    <div class="order-actions">
      <button class="primary" type="button" :disabled="confirming || loading" @click="confirmDelivery">
        确认交付
      </button>
    </div>
  </section>
</template>
