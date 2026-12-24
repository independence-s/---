<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, errorMessage, json } from '../api'
import { dishEmoji, dishTone, formatPrice, saleLabel, type Dish, type Menu, type SaleStatus, type Stall } from '../catalog'

const menu = ref<Menu | null>(null)
const errorText = ref('')
const successText = ref('')
const loading = ref(true)
const saving = ref(false)
const changingStall = ref(false)
const editing = ref<number | null>(null)
const name = ref('')
const price = ref('')
const status = ref<SaleStatus>('AVAILABLE')

function saleTagType(value: SaleStatus): 'success' | 'warning' | 'info' {
  if (value === 'AVAILABLE') return 'success'
  if (value === 'SOLD_OUT') return 'warning'
  return 'info'
}

async function loadMenu() {
  loading.value = true
  errorText.value = ''
  try {
    menu.value = await api<Menu>('/staff/stall')
  } catch (error) {
    errorText.value = errorMessage(error, '本窗口菜单加载失败。')
  } finally {
    loading.value = false
  }
}

function editDish(dish: Dish | null) {
  editing.value = dish?.id ?? null
  name.value = dish?.name ?? ''
  price.value = dish?.price.toFixed(2) ?? ''
  status.value = dish?.saleStatus ?? 'AVAILABLE'
}

async function toggleOrders() {
  if (!menu.value) return
  changingStall.value = true
  errorText.value = ''
  successText.value = ''
  try {
    menu.value.stall = await api<Stall>('/staff/stall', json('PATCH', {
      acceptingOrders: !menu.value.stall.acceptingOrders,
    }))
    successText.value = menu.value.stall.acceptingOrders ? '窗口已恢复接单。' : '窗口已暂停接单。'
  } catch (error) {
    errorText.value = errorMessage(error, '接单状态更新失败。')
  } finally {
    changingStall.value = false
  }
}

async function saveDish() {
  errorText.value = ''
  successText.value = ''
  saving.value = true
  const body = { name: name.value.trim(), price: Number(price.value), saleStatus: status.value }
  try {
    if (editing.value === null) {
      await api<void>('/staff/dishes', json('POST', body))
      successText.value = '菜品已新增。'
    } else {
      await api<Dish>(`/staff/dishes/${editing.value}`, json('PUT', body))
      successText.value = '菜品已更新。'
    }
    editDish(null)
    await loadMenu()
  } catch (error) {
    errorText.value = errorMessage(error, '保存失败，请检查菜名、价格与销售状态。')
  } finally {
    saving.value = false
  }
}

onMounted(loadMenu)
</script>

<template>
  <section class="page-heading">
    <div>
      <p class="eyebrow">STAFF DESK · 窗口工作台</p>
      <h1>窗口管理</h1>
      <p class="subheading">管好这一方菜单：上下架、改价、切换接单状态。</p>
    </div>
  </section>

  <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
  <p v-if="successText" class="success" role="status">{{ successText }}</p>
  <p v-if="loading && !menu" class="muted" role="status">加载中…</p>
  <el-button v-else-if="!menu" round @click="loadMenu">重试</el-button>

  <template v-if="menu">
    <section class="panel staff-hero">
      <div class="staff-hero__id">
        <span class="staff-hero__emoji" aria-hidden="true">🍳</span>
        <div>
          <p class="eyebrow">当前窗口</p>
          <h2>{{ menu.stall.name }}</h2>
        </div>
      </div>
      <div class="staff-hero__actions">
        <el-tag round :type="menu.stall.acceptingOrders ? 'success' : 'warning'">
          {{ menu.stall.acceptingOrders ? '可接单' : '暂停接单' }}
        </el-tag>
        <el-button round :loading="changingStall" :disabled="saving" @click="toggleOrders">
          {{ menu.stall.acceptingOrders ? '暂停接单' : '恢复接单' }}
        </el-button>
      </div>
    </section>

    <div class="staff-layout">
      <section class="panel">
        <div class="panel-heading">
          <h2>本窗口菜品</h2>
          <span class="count-badge">{{ menu.dishes.length }}</span>
        </div>

        <ul v-if="menu.dishes.length" class="staff-dish-list">
          <li v-for="dish in menu.dishes" :key="dish.id" class="staff-dish">
            <span class="staff-dish__emoji" :class="`dish-art--${dishTone(dish.id)}`" aria-hidden="true">
              {{ dishEmoji(dish.name) }}
            </span>
            <div class="staff-dish__body">
              <strong>{{ dish.name }}</strong>
            </div>
            <el-tag size="small" round :type="saleTagType(dish.saleStatus)">{{ saleLabel[dish.saleStatus] }}</el-tag>
            <span class="staff-dish__price">{{ formatPrice(dish.price) }}</span>
            <el-button size="small" round :disabled="saving" :aria-label="`编辑${dish.name}`" @click="editDish(dish)">
              编辑
            </el-button>
          </li>
        </ul>
        <el-empty v-else class="staff-empty" description="暂无菜品" />

        <el-button v-if="editing !== null" round :disabled="saving" @click="editDish(null)">新增菜品</el-button>
      </section>

      <section class="panel editor" aria-labelledby="dish-editor-title">
        <p class="eyebrow">EDITOR</p>
        <h2 id="dish-editor-title">{{ editing === null ? '新增菜品' : '编辑菜品' }}</h2>
        <p class="subheading">修改后立即对师生生效，历史订单仍保留原价格快照。</p>
        <form class="form" @submit.prevent="saveDish">
          <label class="field">
            <span>菜名</span>
            <el-input v-model="name" maxlength="80" placeholder="例如：鸡腿饭" :disabled="saving" />
          </label>
          <label class="field">
            <span>价格（元）</span>
            <el-input v-model="price" inputmode="decimal" placeholder="0.00" :disabled="saving" />
          </label>
          <label class="field">
            <span>销售状态</span>
            <el-select v-model="status" :disabled="saving">
              <el-option v-for="(label, value) in saleLabel" :key="value" :label="label" :value="value" />
            </el-select>
          </label>
          <el-button type="primary" round :loading="saving" :disabled="changingStall" native-type="submit">
            {{ saving ? '保存中…' : '保存菜品' }}
          </el-button>
        </form>
      </section>
    </div>
  </template>
</template>
