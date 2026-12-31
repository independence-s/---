<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { api, ApiError, errorMessage, json } from '../api'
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
const stockEdit = ref<{ id: number; mode: 'restock' | 'remaining'; previousQuantity: number | null } | null>(null)
const stockQuantity = ref('')
let draftRequest: AbortController | undefined
let refreshTimer: number | undefined
const busy = computed(() => loading.value || saving.value)
const confirmed = computed(() => rows.value.filter(row => row.todayStockId !== null))
const candidates = computed(() => rows.value.filter(row => row.todayStockId === null && row.saleStatus !== 'OFF_SHELF'))
const picked = computed(() => candidates.value.filter(row => row.selected))
const hasYesterday = computed(() => rows.value.some(row => row.yesterdayStockId !== null))
const validPreparation = computed(() => picked.value.length > 0
  && picked.value.every(row => row.quantity.trim() === '' || /^\d{1,6}$/.test(row.quantity.trim())))
const validStockQuantity = computed(() => {
  if (!stockEdit.value || !/^\d{1,6}$/.test(stockQuantity.value.trim())) return false
  const quantity = Number(stockQuantity.value)
  return stockEdit.value.mode === 'restock' ? quantity > 0 : quantity !== stockEdit.value.previousQuantity
})

function readDraft(draft: Draft) {
  const previous = new Map(bizDate.value === draft.bizDate ? rows.value.map(row => [row.dishId, row]) : [])
  bizDate.value = draft.bizDate
  rows.value = draft.items.map(item => {
    const prior = previous.get(item.dishId)
    const edited = prior && (prior.selected || prior.quantity !== (prior.defaultStock?.toString() ?? ''))
    return { ...item, selected: prior?.selected ?? false, quantity: edited ? prior.quantity : item.defaultStock?.toString() ?? '' }
  })
  if (!confirmed.value.some(row => row.todayStockId === stockEdit.value?.id)) stockEdit.value = null
}

async function refresh(quiet = false) {
  if (quiet && (document.hidden || busy.value || draftRequest)) return
  draftRequest?.abort()
  const request = new AbortController()
  draftRequest = request
  if (!quiet) {
    loading.value = true
    errorText.value = ''
  }
  try {
    const draft = await api<Draft>('/staff/daily-prep', { signal: request.signal })
    if (!request.signal.aborted) readDraft(draft)
  } catch (error) {
    if (!quiet && !request.signal.aborted) errorText.value = errorMessage(error, '无法加载备菜信息，请刷新后重试。')
  } finally {
    if (draftRequest === request) {
      draftRequest = undefined
      if (!quiet) loading.value = false
    }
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
  draftRequest?.abort()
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

function editStock(row: PrepItem, mode: 'restock' | 'remaining') {
  if (row.todayStockId === null) return
  stockEdit.value = { id: row.todayStockId, mode, previousQuantity: row.remainingStock }
  stockQuantity.value = mode === 'remaining' ? row.remainingStock?.toString() ?? '' : ''
}

async function saveStock() {
  const edit = stockEdit.value
  if (busy.value || !edit || !validStockQuantity.value) return
  saving.value = true
  draftRequest?.abort()
  errorText.value = successText.value = ''
  const adding = edit.mode === 'restock'
  try {
    const body = { bizDate: bizDate.value, quantity: Number(stockQuantity.value) }
    const endpoint = `/staff/daily-prep/${edit.id}/${adding ? 'restock' : 'remaining-stock'}`
    readDraft(await api<Draft>(endpoint, adding ? json('POST', body)
      : json('PUT', { ...body, previousQuantity: edit.previousQuantity })))
    stockEdit.value = null
    successText.value = adding ? '已补货。' : '今日可售余量已更新。'
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) {
      stockEdit.value = null
      await refresh()
    }
    errorText.value = errorMessage(error, '库存更新失败，请检查份数。')
  } finally {
    saving.value = false
  }
}

function refreshVisible() {
  void refresh(true)
}

onMounted(() => {
  void refresh()
  refreshTimer = window.setInterval(refreshVisible, 3_000)
  document.addEventListener('visibilitychange', refreshVisible)
})
onUnmounted(() => {
  draftRequest?.abort()
  window.clearInterval(refreshTimer)
  document.removeEventListener('visibilitychange', refreshVisible)
})
watch(() => props.catalogRevision, () => refresh())
</script>

<template>
  <section class="panel prep-panel" aria-labelledby="daily-prep-title" :aria-busy="busy">
    <div class="panel-heading prep-heading">
      <div>
        <h2 id="daily-prep-title">每日备菜</h2>
        <p v-if="bizDate" class="muted">{{ bizDate }} · 已确认 {{ confirmed.length }} 道菜</p>
      </div>
      <el-button round :loading="loading" :disabled="busy" @click="refresh()">刷新备菜</el-button>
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
          <form v-if="stockEdit && row.todayStockId === stockEdit.id" class="prep-restock" @submit.prevent="saveStock">
            <el-input v-model="stockQuantity" inputmode="numeric" maxlength="6"
              :placeholder="stockEdit.mode === 'restock' ? '增加份数' : '可售余量'"
              :aria-label="row.name + (stockEdit.mode === 'restock' ? '的补货份数' : '的今日可售余量')" :disabled="busy" />
            <el-button type="primary" round size="small" native-type="submit" :disabled="busy || !validStockQuantity">
              {{ stockEdit.mode === 'restock' ? '确认补货' : '保存余量' }}
            </el-button>
            <el-button round size="small" :disabled="busy" @click="stockEdit = null">取消</el-button>
          </form>
          <div v-else class="prep-actions">
            <el-button round size="small" :disabled="busy" @click="editStock(row, 'remaining')">设置余量</el-button>
            <el-button v-if="row.plannedStock !== null" round size="small" :disabled="busy" @click="editStock(row, 'restock')">补货</el-button>
          </div>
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
