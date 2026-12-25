<script setup lang="ts">
import { formatPrice } from '../catalog'
import type { PaymentMethod } from '../orders'

defineProps<{
  stallName: string
  items: { dishId: number; name: string; quantity: number; expectedPrice: number }[]
  total: number
  submitting: boolean
  canSubmit: boolean
  errorText: string
}>()

const open = defineModel<boolean>({ required: true })
const paymentMethod = defineModel<PaymentMethod>('paymentMethod', { required: true })
const emit = defineEmits<{ confirm: [] }>()
</script>

<template>
  <el-dialog
    v-model="open"
    title="费用支付"
    width="min(34rem, calc(100vw - 2rem))"
    align-center
    append-to-body
    :close-on-click-modal="false"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
  >
    <div class="checkout">
      <p v-if="stallName" class="checkout-stall">{{ stallName }}</p>
      <ul v-if="items.length" class="checkout-lines" aria-label="费用明细">
        <li v-for="item in items" :key="item.dishId">
          <span>{{ item.name }} <small>×{{ item.quantity }}</small></span>
          <strong>{{ formatPrice(item.expectedPrice * item.quantity) }}</strong>
        </li>
      </ul>
      <p v-else class="muted" role="status">餐篮暂无可结算的菜品。</p>
      <div class="detail-total"><span>订单合计</span><strong>{{ formatPrice(total) }}</strong></div>

      <fieldset class="checkout-methods" :disabled="submitting">
        <legend>支付方式</legend>
        <el-radio-group v-model="paymentMethod" aria-label="支付方式">
          <el-radio value="SIMULATED" border>模拟线上支付</el-radio>
          <el-radio value="ON_SITE" border>到店支付</el-radio>
        </el-radio-group>
        <p class="muted">{{ paymentMethod === 'SIMULATED' ? '仅用于演示，不会扣款。' : '取餐时出示取餐码并现场付款。' }}</p>
      </fieldset>
      <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
    </div>

    <template #footer>
      <el-button round :disabled="submitting" @click="open = false">返回餐篮</el-button>
      <el-button type="primary" round :loading="submitting" :disabled="!canSubmit" @click="emit('confirm')">
        {{ paymentMethod === 'SIMULATED' ? '确认模拟支付' : '确认下单' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.checkout { display: grid; gap: .9rem; }
.checkout-stall { color: var(--ink); font-size: 1rem; font-weight: 750; }
.checkout-lines { display: grid; gap: .6rem; max-height: min(42dvh, 14rem); overflow: auto; margin: 0; padding: .25rem 0; list-style: none; }
.checkout-lines li { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: .75rem; color: var(--ink); }
.checkout-lines li span { overflow-wrap: anywhere; }
.checkout-lines small { margin-left: .3rem; color: var(--muted); white-space: nowrap; }
.checkout-lines strong { font-variant-numeric: tabular-nums; }
.checkout-methods { display: grid; gap: .65rem; min-inline-size: 0; margin: 0; padding: .85rem 0 0; border: 0; }
.checkout-methods legend { padding: 0; color: var(--ink); font-weight: 750; }
.checkout-methods :deep(.el-radio-group) { gap: .5rem; }
.checkout-methods :deep(.el-radio) { margin: 0; }
.checkout-methods p { font-size: .85rem; }
.checkout .alert { margin: 0; }
</style>
