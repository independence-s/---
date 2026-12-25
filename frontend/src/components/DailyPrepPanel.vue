<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { api, errorMessage, json } from '../api'
import { formatPrice, type SaleStatus } from '../catalog'

interface PrepItem {
  dishId: number
  name: string
  saleStatus: SaleStatus
  defaultStock: number | null
  yesterdayStockId: number | null
  yesterdayPlannedStock: number | null
  todayStockId: number | null
  salePrice: number | null
  plannedStock: number | null
  remainingStock: number | null
}

interface Draft {
  bizDate: string
  items: PrepItem[]
}

interface DraftRow extends PrepItem {
  selected: boolean
  quantity: string
}

const props = defineProps<{ catalogRevision: number }>()
const bizDate = ref('')
const rows = ref<DraftRow[]>([])
const loading = ref(false)
const saving = ref(false)
const errorText = ref('')
const successText = ref('')
const restockId = ref<number | null>(null)
const restockQuantity = ref('')
const busy = computed(() => loading.value || saving.value)
const confirmed = computed(() => rows.value.filter(row => row.todayStockId !== null))
const candidates = computed(() => rows.value.filter(row => row.todayStockId === null && row.saleStatus !== 'OFF_SHELF'))
const picked = computed(() => candidates.value.filter(row => row.selected))
const hasYesterday = computed(() => rows.value.some(row => row.yesterdayStockId !== null))
const validPreparation = computed(() => picked.value.length > 0
  && picked.value.every(row => row.quantity.trim() === '' || /^\d{1,6}$/.test(row.quantity.trim())))
const validRestock = computed(() => /^\d{1,6}$/.test(restockQuantity.value.trim()) && Number(restockQuantity.value) > 0)

function readDraft(draft: Draft) {
  const previous = new Map(bizDate.value === draft.bizDate ? rows.value.map(row => [row.dishId, row]) : [])
  bizDate.value = draft.bizDate
  rows.value = draft.items.map(item => ({
    ...item,
    selected: previous.get(item.dishId)?.selected ?? false,
    quantity: previous.get(item.dishId)?.quantity ?? item.defaultStock?.toString() ?? '',
  }))
  if (!confirmed.value.some(row => row.todayStockId === restockId.value)) restockId.value = null
}

async function refresh() {
  loading.value = true
  errorText.value = ''
  try {
    readDraft(await api<Draft>('/staff/daily-prep'))
  } catch (error) {
    errorText.value = errorMessage(error, '无法加载备菜信息，请刷新后重试。')
  } finally {
    loading.value = false
  }
}

function applyDefaults(yesterday: boolean) {
  successText.value = ''
  candidates.value.forEach(row => {
    const reuse = yesterday && row.yesterdayStockId !== null
    row.selected = !yesterday || reuse
    row.quantity = (reuse ? row.yesterdayPlannedStock : row.defaultStock)?.toString() ?? ''
  })
}

async function confirm() {
  if (busy.value || !validPreparation.value) return
  saving.value = true
  errorText.value = successText.value = ''
  try {
    const items = picked.value.map(row => ({
      dishId: row.dishId,
      plannedStock: row.quantity.trim() === '' ? null : Number(row.quantity),
    }))
    readDraft(await api<Draft>('/staff/daily-prep', json('POST', { bizDate: bizDate.value, items })))
    successText.value = '今日备菜已确认。'
  } catch (error) {
    errorText.value = errorMessage(error, '备菜确认失败，请核对菜品和备菜量。')
  } finally {
    saving.value = false
  }
}

function openRestock(stockId: number | null) {
  restockId.value = stockId
  restockQuantity.value = ''
}

async function restock() {
  if (busy.value || restockId.value === null || !validRestock.value) return
  saving.value = true
  errorText.value = successText.value = ''
  try {
    readDraft(await api<Draft>(`/staff/daily-prep/${restockId.value}/restock`, json('POST', {
      bizDate: bizDate.value,
      quantity: Number(restockQuantity.value),
    })))
    restockId.value = null
    successText.value = '已补货。'
  } catch (error) {
    errorText.value = errorMessage(error, '补货失败，请检查份数。')
  } finally {
    saving.value = false
  }
}

onMounted(refresh)
watch(() => props.catalogRevision, refresh)
</script>

<template>
  <section class="panel prep-panel" aria-labelledby="daily-prep-title" :aria-busy="busy">
    <div class="panel-heading prep-heading">
      <div>
        <h2 id="daily-prep-title">每日备菜</h2>
        <p v-if="bizDate" class="muted">{{ bizDate }} · 已确认 {{ confirmed.length }} 道菜</p>
      </div>
      <el-button round :loading="loading" :disabled="busy" @click="refresh">刷新备菜</el-button>
    </div>
    <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
    <p v-if="successText" class="success" role="status">{{ successText }}</p>

    <div v-if="candidates.length">
      <div class="prep-actions">
        <el-button type="primary" round plain :disabled="busy || !hasYesterday" @click="applyDefaults(true)">沿用昨日菜单</el-button>
        <el-button round :disabled="busy" @click="applyDefaults(false)">按默认备菜量</el-button>
      </div>
      <p class="muted prep-help">{{ hasYesterday ? '勾选今天供应的菜品，确认前可调整备菜量。'
        : '昨日没有备菜记录，可以按默认备菜量或手动选菜。' }} 份数留空表示不限量。</p>
      <form class="prep-form" @submit.prevent="confirm">
        <ul class="prep-list">
          <li v-for="row in candidates" :key="row.dishId" class="prep-row">
            <label class="prep-dish"><input v-model="row.selected" type="checkbox" :disabled="busy"> {{ row.name }}</label>
            <span v-if="row.yesterdayStockId !== null" class="muted prep-meta">
              昨日备菜 {{ row.yesterdayPlannedStock === null ? '不限量' : row.yesterdayPlannedStock + ' 份' }}
            </span>
            <el-input v-model="row.quantity" class="prep-quantity" inputmode="numeric" maxlength="6" placeholder="不限量"
              :aria-label="row.name + '的备菜量'" :disabled="busy || !row.selected" />
          </li>
        </ul>
        <el-button type="primary" round native-type="submit" :disabled="busy || !validPreparation">
          确认备菜<span v-if="picked.length">（{{ picked.length }} 道）</span>
        </el-button>
      </form>
    </div>
    <p v-else-if="!loading && !confirmed.length && !errorText" class="muted">请先新增或上架菜品。</p>

    <div v-if="confirmed.length" class="prep-confirmed">
      <h3>今日库存</h3>
      <ul class="prep-list">
        <li v-for="row in confirmed" :key="row.dishId" class="prep-row">
          <strong class="prep-dish">{{ row.name }}</strong>
          <span class="muted prep-meta">
            {{ row.plannedStock === null ? '不限量' : `已备 ${row.plannedStock} 份 · 剩 ${row.remainingStock} 份` }}
            <template v-if="row.salePrice !== null"> · {{ formatPrice(row.salePrice) }}</template>
            <template v-if="row.saleStatus === 'OFF_SHELF'"> · 已下架</template>
          </span>
          <el-button v-if="row.plannedStock !== null && row.todayStockId !== restockId" round size="small" :disabled="busy"
            @click="openRestock(row.todayStockId)">补货</el-button>
          <form v-if="row.todayStockId === restockId" class="prep-restock" @submit.prevent="restock">
            <el-input v-model="restockQuantity" inputmode="numeric" maxlength="6" placeholder="增加份数"
              :aria-label="row.name + '的补货份数'" :disabled="busy" />
            <el-button type="primary" round size="small" native-type="submit" :disabled="busy || !validRestock">确认补货</el-button>
            <el-button round size="small" :disabled="busy" @click="openRestock(null)">取消</el-button>
          </form>
        </li>
      </ul>
    </div>
  </section>
</template>

<style scoped>
.prep-panel { display: grid; gap: .85rem; }
.prep-heading, .prep-actions { flex-wrap: wrap; }
.prep-heading p, .prep-help { margin: .2rem 0; }
.prep-help { font-size: .85rem; }
.prep-actions, .prep-form, .prep-restock { display: flex; gap: .5rem; align-items: center; }
.prep-actions .el-button, .prep-restock .el-button { margin: 0; }
.prep-form { flex-direction: column; align-items: flex-start; }
.prep-list { list-style: none; margin: 0; padding: 0; width: 100%; }
.prep-row { display: flex; align-items: center; flex-wrap: wrap; gap: .4rem .75rem; padding: .45rem 0; border-bottom: 1px solid var(--line); }
.prep-dish { flex: 1 1 11rem; overflow-wrap: anywhere; }
.prep-dish input { accent-color: var(--brand); }
.prep-meta { font-size: .85rem; }
.prep-quantity { width: 6rem; }
.prep-restock { flex-wrap: wrap; }
.prep-restock .el-input { width: 6rem; }
.prep-confirmed h3 { margin: 0 0 .25rem; }
</style>
