<script setup lang="ts">
import { ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import { dishEmoji, formatPrice } from '../catalog'
import { orderLabel, type Order, type OrderDetail, type OrderStatus } from '../orders'

const code = ref('')
const detail = ref<OrderDetail | null>(null)
const loading = ref(false)
const confirming = ref(false)
const errorText = ref('')
const successText = ref('')

function statusClass(status: OrderStatus) {
  return `status-${status.toLowerCase()}`
}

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
  <section class="pickup-hero">
    <p class="eyebrow">PICKUP CHECK · 取餐核验</p>
    <h1>核对取餐码，<span class="accent">把餐交到手上</span></h1>
    <p class="subheading">输入师生订单上的 6 位取餐码，核对订单与金额后确认交付。</p>
    <form class="pickup-form" @submit.prevent="lookup">
      <el-input
        v-model="code"
        class="pickup-code-input"
        maxlength="6"
        inputmode="numeric"
        placeholder="000000"
        aria-label="取餐码"
        :disabled="loading || confirming"
        @input="clearLookup"
      >
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-button type="primary" size="large" round :loading="loading" :disabled="confirming" native-type="submit">
        {{ loading ? '查询中…' : '查询取餐码' }}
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
    <div class="detail-total">
      <span>应付金额</span>
      <strong>{{ formatPrice(detail.order.total) }}</strong>
    </div>
    <div class="pickup-actions">
      <el-button type="primary" round :loading="confirming" :disabled="loading" @click="confirmDelivery">
        确认交付
      </el-button>
    </div>
  </section>
</template>
