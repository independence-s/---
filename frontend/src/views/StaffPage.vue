<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { api, ApiError, errorMessage, json } from '../api'
import { useWaitingDiners } from '../useWaitingDiners'
import { dishEmoji, dishPhoto, dishTone, formatPrice, saleLabel, type Dish, type Menu, type SaleStatus, type Stall } from '../catalog'

const menu = ref<Menu | null>(null)
const waitingLabel = useWaitingDiners(() => menu.value ? [menu.value.stall] : [])
const errorText = ref('')
const successText = ref('')
const loading = ref(true)
const saving = ref(false)
const changingStall = ref(false)
const editing = ref<number | null>(null)
const name = ref('')
const price = ref('')
const status = ref<SaleStatus>('AVAILABLE')
const stock = ref('')
const previousStock = ref<number | null>(null)
const savedPhoto = ref<string | null>(null)
const photo = ref<File | null>(null)
const preview = ref('')
const removing = ref(false)
const photoInput = ref<HTMLInputElement>()
const editor = ref<HTMLElement>()
const formError = ref('')
const previewUrl = computed(() => preview.value || dishPhoto({
  name: name.value.trim(), photoId: removing.value ? null : savedPhoto.value,
}))

function clearSelection() {
  if (preview.value) URL.revokeObjectURL(preview.value)
  preview.value = ''
  photo.value = null
  if (photoInput.value) photoInput.value.value = ''
}

function choosePhoto() {
  const file = photoInput.value?.files?.[0]
  if (!file) return
  formError.value = ''
  if (!['image/jpeg', 'image/png'].includes(file.type) || !file.size || file.size > 5 * 1024 * 1024) {
    formError.value = '请选择 5 MB 以内的 JPG 或 PNG 图片。'
    if (photoInput.value) photoInput.value.value = ''
    return
  }
  clearSelection()
  photo.value = file
  preview.value = URL.createObjectURL(file)
  removing.value = false
}

function displayStatus(dish: Dish): SaleStatus {
  return dish.stock === 0 && dish.saleStatus === 'AVAILABLE' ? 'SOLD_OUT' : dish.saleStatus
}

async function toggleShelf(dish: Dish) {
  const saleStatus = dish.saleStatus === 'OFF_SHELF' ? 'AVAILABLE' : 'OFF_SHELF'
  saving.value = true
  successText.value = errorText.value = ''
  try {
    const updated = await api<Dish>(`/staff/dishes/${dish.id}`, json('PATCH', { saleStatus }))
    Object.assign(dish, updated)
    if (editing.value === dish.id) status.value = updated.saleStatus
    successText.value = saleStatus === 'OFF_SHELF' ? `${dish.name} 已下架。`
      : `${dish.name} 已上架。${dish.stock === 0 ? '当前库存为 0，补货后可售。' : ''}`
  } catch (error) {
    errorText.value = errorMessage(error, '更新销售状态失败。')
  } finally {
    saving.value = false
  }
}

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
    errorText.value = errorMessage(error, '本店菜单加载失败。')
  } finally {
    loading.value = false
  }
}

function editDish(dish: Dish | null) {
  clearSelection()
  formError.value = ''
  previousStock.value = dish?.stock ?? null
  stock.value = dish?.stock?.toString() ?? ''
  savedPhoto.value = dish?.photoId ?? null
  removing.value = false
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
    successText.value = menu.value.stall.acceptingOrders ? '本店已恢复接单。' : '本店已暂停接单。'
  } catch (error) {
    errorText.value = errorMessage(error, '接单状态更新失败。')
  } finally {
    changingStall.value = false
  }
}

async function saveDish() {
  if (saving.value) return
  formError.value = errorText.value = ''
  successText.value = ''
  if (!name.value.trim() || !/^\d{1,8}(\.\d{1,2})?$/.test(price.value.trim())) {
    formError.value = '请填写菜名和有效价格，价格最多保留两位小数。'
    return
  }
  if (stock.value.trim() && !/^\d{1,6}$/.test(stock.value.trim())) {
    formError.value = '剩余份数请填 0 到 999999 之间的整数，或留空表示不限量。'
    return
  }
  saving.value = true
  const count = stock.value.trim() === '' ? null : Number(stock.value)
  const changed = count !== previousStock.value
  const body = {
    name: name.value.trim(), price: Number(price.value), saleStatus: status.value,
    stock: changed ? count : null, previousStock: previousStock.value, unlimited: changed && count === null,
    removePhoto: removing.value,
  }
  try {
    const creating = editing.value === null
    const method = creating ? 'POST' : 'PUT'
    const path = creating ? '/staff/dishes' : `/staff/dishes/${editing.value}`
    let options = json(method, body)
    if (photo.value) {
      const form = new FormData()
      form.set('dish', new Blob([JSON.stringify(body)], { type: 'application/json' }))
      form.set('photo', photo.value)
      options = { method, body: form }
    }
    await api(path, options)
    successText.value = creating ? '菜品已新增。' : '菜品已更新。'
    editDish(null)
    await loadMenu()
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await loadMenu()
    formError.value = error instanceof ApiError && error.status === 400 && error.message
      ? error.message : errorMessage(error, '保存失败，请检查菜品信息与图片。')
  } finally {
    saving.value = false
  }
}

onMounted(loadMenu)
onUnmounted(clearSelection)
</script>

<template>
  <section class="page-heading">
    <div>
      <p class="eyebrow">STAFF DESK · 商家工作台</p>
      <h1>店铺管理</h1>
      <p class="subheading">管理菜品图片、剩余份数和上架状态。</p>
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
          <p class="eyebrow">{{ menu.stall.canteenName }} · {{ menu.stall.floorNumber }} 楼 · {{ waitingLabel(menu.stall.id) }}</p>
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
          <h2>本店菜品</h2>
          <el-button size="small" round :disabled="saving || loading" @click="loadMenu">刷新库存</el-button>
        </div>

        <ul v-if="menu.dishes.length" class="staff-dish-list">
          <li v-for="dish in menu.dishes" :key="dish.id" class="staff-dish">
            <img v-if="dishPhoto(dish)" class="staff-dish__photo" :src="dishPhoto(dish)" alt="" loading="lazy">
            <span v-else class="staff-dish__emoji" :class="`dish-art--${dishTone(dish.id)}`" aria-hidden="true">
              {{ dishEmoji(dish.name) }}
            </span>
            <div class="staff-dish__body">
              <strong>{{ dish.name }}</strong>
              <small class="muted">{{ dish.stock == null ? '不限量' : `剩 ${dish.stock} 份` }}</small>
            </div>
            <el-tag size="small" round :type="saleTagType(displayStatus(dish))">{{ saleLabel[displayStatus(dish)] }}</el-tag>
            <span class="staff-dish__price">{{ formatPrice(dish.price) }}</span>
            <el-button size="small" round :disabled="saving || loading" @click="toggleShelf(dish)">
              {{ dish.saleStatus === 'OFF_SHELF' ? '上架' : '下架' }}
            </el-button>
            <el-button size="small" round :disabled="saving" :aria-label="`编辑${dish.name}`" @click="editDish(dish); editor?.scrollIntoView({ block: 'nearest' })">
              编辑
            </el-button>
          </li>
        </ul>
        <el-empty v-else class="staff-empty" description="暂无菜品" />

        <el-button v-if="editing !== null" round :disabled="saving" @click="editDish(null)">新增菜品</el-button>
      </section>

      <section ref="editor" class="panel editor" aria-labelledby="dish-editor-title">
        <p class="eyebrow">EDITOR</p>
        <h2 id="dish-editor-title">{{ editing === null ? '新增菜品' : '编辑菜品' }}</h2>
        <p class="subheading">修改后立即对师生生效，历史订单仍保留原价格快照。</p>
        <form class="form" @submit.prevent="saveDish">
          <div class="field">
            <span>菜品图片</span>
            <img v-if="previewUrl" class="photo-preview" :src="previewUrl" alt="菜品图片预览">
            <input ref="photoInput" hidden type="file" accept="image/jpeg,image/png" @change="choosePhoto">
            <div class="photo-actions">
              <el-button round size="small" :disabled="saving" @click="photoInput?.click()">
                {{ previewUrl ? '更换图片' : '上传图片' }}
              </el-button>
              <el-button v-if="photo" link :disabled="saving" @click="clearSelection">撤销选择</el-button>
              <el-button v-else-if="savedPhoto" link :disabled="saving" @click="removing = !removing">
                {{ removing ? '恢复原图' : '移除上传图' }}
              </el-button>
            </div>
            <small class="muted">JPG、PNG，最大 5 MB。{{ previewUrl && !photo && (!savedPhoto || removing) ? '当前为示意图。' : '' }}</small>
          </div>
          <label class="field">
            <span>菜名</span>
            <el-input v-model="name" maxlength="80" placeholder="例如：鸡腿饭" :disabled="saving" />
          </label>
          <label class="field">
            <span>价格（元）</span>
            <el-input v-model="price" inputmode="decimal" placeholder="0.00" :disabled="saving" />
          </label>
          <label class="field">
            <span>剩余份数</span>
            <el-input v-model="stock" inputmode="numeric" placeholder="留空不限量，填 0 表示售罄" :disabled="saving" />
          </label>
          <label class="field">
            <span>销售状态</span>
            <el-select v-model="status" :disabled="saving">
              <el-option v-for="(label, value) in saleLabel" :key="value" :label="label" :value="value" />
            </el-select>
          </label>
          <small v-if="status === 'AVAILABLE' && stock.trim() && Number(stock) === 0" class="muted">库存为 0，菜单中将显示售罄。</small>
          <p v-if="formError" class="alert" role="alert">{{ formError }}</p>
          <el-button type="primary" round :loading="saving" :disabled="changingStall || loading" native-type="submit">
            {{ saving ? '保存中…' : '保存菜品' }}
          </el-button>
        </form>
      </section>
    </div>
  </template>
</template>

<style scoped>
.staff-dish__photo { width: 3.2rem; height: 2.8rem; object-fit: cover; border-radius: .6rem; }
.staff-dish .el-button + .el-button { margin-left: 0; }
.photo-preview { width: 100%; aspect-ratio: 1.58; border-radius: .65rem; object-fit: cover; }
.photo-actions { display: flex; align-items: center; flex-wrap: wrap; gap: .4rem; }
.editor { scroll-margin-top: 7rem; }
@media (max-width: 560px), (min-width: 761px) and (max-width: 960px) {
  .staff-dish { display: grid; grid-template-columns: auto minmax(0, 1fr) auto auto; gap: .4rem; }
  .staff-dish__photo, .staff-dish__emoji { grid-row: span 2; }
  .staff-dish__body { grid-column: span 2; }
  .staff-dish__price { text-align: left; min-width: 0; }
}
</style>
