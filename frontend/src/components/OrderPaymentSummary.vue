<script setup lang="ts">
import { formatPrice } from '../catalog'
import type { Order } from '../orders'

defineProps<{ order: Pick<Order, 'total' | 'paymentMethod'> }>()
</script>

<template>
  <div class="detail-total">
    <div class="payment-label">
      <span>{{ order.paymentMethod === 'SIMULATED' ? '订单金额' : '应付金额' }}</span>
      <small v-if="order.paymentMethod === 'SIMULATED'" class="simulation">模拟支付成功 · 未实际扣款</small>
      <small v-else class="muted">到店支付</small>
    </div>
    <strong>{{ formatPrice(order.total) }}</strong>
  </div>
</template>

<style scoped>
.payment-label { display: grid; gap: .25rem; }
.payment-label small { font-size: .82rem; }
.simulation { color: #245535; font-weight: 650; }
</style>
