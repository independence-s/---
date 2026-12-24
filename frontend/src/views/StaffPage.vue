<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, errorMessage, json } from '../api'
import { formatPrice, saleLabel, type Dish, type Menu, type SaleStatus, type Stall } from '../catalog'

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
  <h1>窗口管理</h1>
  <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
  <p v-if="successText" class="success" role="status">{{ successText }}</p>
  <p v-if="loading && !menu" class="muted" role="status">加载中…</p>
  <button v-else-if="!menu" type="button" class="secondary" @click="loadMenu">重试</button>
  <template v-if="menu">
    <div class="panel section-heading stall-summary">
      <div>
        <h2>{{ menu.stall.name }}</h2>
        <span class="tag" :class="{ mutedTag: !menu.stall.acceptingOrders }">
          {{ menu.stall.acceptingOrders ? '可接单' : '暂停接单' }}
        </span>
      </div>
      <button type="button" class="secondary" :disabled="changingStall || saving" @click="toggleOrders">
        {{ menu.stall.acceptingOrders ? '暂停接单' : '恢复接单' }}
      </button>
    </div>

    <div class="staff-grid">
      <section class="panel menu">
        <div class="section-heading">
          <h2>本窗口菜品</h2>
          <button v-if="editing !== null" class="secondary" type="button" :disabled="saving" @click="editDish(null)">
            新增菜品
          </button>
        </div>
        <ul v-if="menu.dishes.length" class="dish-list">
          <li v-for="dish in menu.dishes" :key="dish.id" class="dish-row">
            <span class="dish-name">{{ dish.name }}</span>
            <span class="tag" :class="{ mutedTag: dish.saleStatus !== 'AVAILABLE' }">{{ saleLabel[dish.saleStatus] }}</span>
            <span class="price">{{ formatPrice(dish.price) }}</span>
            <button
              type="button"
              class="secondary edit-button"
              :aria-label="`编辑${dish.name}`"
              :disabled="saving"
              @click="editDish(dish)"
            >编辑</button>
          </li>
        </ul>
        <p v-else class="muted">暂无菜品。</p>
      </section>

      <section class="panel editor" aria-labelledby="dish-editor-title">
        <h2 id="dish-editor-title">{{ editing === null ? '新增菜品' : '编辑菜品' }}</h2>
        <form class="form" @submit.prevent="saveDish">
          <label class="field">
            <span>菜名</span>
            <input v-model="name" maxlength="80" required :disabled="saving">
          </label>
          <label class="field">
            <span>价格（元）</span>
            <input v-model="price" inputmode="decimal" pattern="[0-9]{1,8}([.][0-9]{1,2})?" required :disabled="saving">
          </label>
          <label class="field">
            <span>销售状态</span>
            <select v-model="status" :disabled="saving">
              <option v-for="(label, value) in saleLabel" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
          <button type="submit" class="primary" :disabled="saving || changingStall">
            {{ saving ? '保存中…' : '保存菜品' }}
          </button>
        </form>
      </section>
    </div>
  </template>
</template>
