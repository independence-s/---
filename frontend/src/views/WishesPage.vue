<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { api, errorMessage, json } from '../api'
import type { Canteen, Stall } from '../catalog'

const { staff } = defineProps<{ staff: boolean }>()
const route = useRoute()
const wishList = ref<Wish[]>([])
const loading = ref(false)
const listError = ref('')
const canteens = ref<Canteen[]>([])
const stalls = ref<Stall[]>([])
const canteenId = ref<number | null>(null)
const stallId = ref<number | null>(null)
const loadingChoices = ref(false)
const choicesError = ref('')
const dishName = ref('')
const note = ref('')
const sending = ref(false)
const submitError = ref('')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })

interface Wish {
  id: number
  canteenName: string
  floorNumber: number
  stallName: string
  dishName: string
  note: string | null
  createdAt: string
}

async function loadWishes() {
  if (loading.value) return
  loading.value = true
  listError.value = ''
  try {
    wishList.value = await api<Wish[]>(staff ? '/staff/wishes' : '/wishes')
  } catch (error) {
    listError.value = errorMessage(error, '心愿加载失败，请重试。')
  } finally {
    loading.value = false
  }
}

async function loadChoices(preferredCanteen?: number, preferredStall?: number) {
  if (loadingChoices.value) return
  loadingChoices.value = true
  choicesError.value = ''
  stalls.value = []
  stallId.value = null
  try {
    if (!canteens.value.length) canteens.value = await api<Canteen[]>('/catalog/canteens')
    const selected = canteens.value.find(canteen => canteen.id === preferredCanteen) ?? canteens.value[0]
    canteenId.value = selected?.id ?? null
    if (selected) {
      stalls.value = await api<Stall[]>(`/catalog/canteens/${selected.id}/stalls`)
      stallId.value = stalls.value.find(stall => stall.id === preferredStall)?.id ?? null
    }
  } catch (error) {
    choicesError.value = errorMessage(error, '商家加载失败，请重试。')
  } finally {
    loadingChoices.value = false
  }
}

async function submitWish() {
  if (staff || stallId.value === null || !dishName.value.trim() || sending.value || loading.value) return
  sending.value = true
  submitError.value = ''
  try {
    await api('/wishes', json('POST', {
      stallId: stallId.value,
      dishName: dishName.value.trim(),
      note: note.value.trim() || null,
    }))
    dishName.value = ''
    note.value = ''
    ElMessage.success('心愿已发送给商家。')
    await loadWishes()
  } catch (error) {
    submitError.value = errorMessage(error, '心愿提交失败，请重试。')
  } finally {
    sending.value = false
  }
}

onMounted(() => {
  void loadWishes()
  if (!staff) void loadChoices(Number(route.query.canteen), Number(route.query.stall))
})
</script>

<template>
  <section class="page-heading">
    <div>
      <h1>{{ staff ? '菜品心愿' : '我的心愿' }}</h1>
      <p class="subheading">{{ staff ? '查看师生发给本店的菜品建议。' : '告诉商家你想吃什么。' }}</p>
    </div>
    <el-button round :loading="loading" :disabled="sending" @click="loadWishes">
      <el-icon aria-hidden="true" class="refresh-icon"><Refresh /></el-icon>刷新
    </el-button>
  </section>

  <div class="wishes-layout" :class="{ 'wishes-layout--staff': staff }">
    <section v-if="!staff" class="panel" aria-labelledby="wish-form-title">
      <div class="panel-heading"><h2 id="wish-form-title">提交菜品心愿</h2></div>
      <form class="form" @submit.prevent="submitWish">
        <label class="field">
          <span>食堂</span>
          <el-select :model-value="canteenId" :disabled="loadingChoices || sending" aria-label="食堂"
            placeholder="选择食堂" @change="loadChoices(Number($event))">
            <el-option v-for="canteen in canteens" :key="canteen.id" :label="canteen.name" :value="canteen.id" />
          </el-select>
        </label>
        <label class="field">
          <span>商家</span>
          <el-select v-model="stallId" :loading="loadingChoices" :disabled="loadingChoices || sending || !stalls.length"
            aria-label="商家" placeholder="选择商家">
            <el-option v-for="stall in stalls" :key="stall.id" :label="`${stall.floorNumber} 楼 · ${stall.name}`" :value="stall.id" />
          </el-select>
        </label>
        <div v-if="choicesError">
          <p class="alert" role="alert">{{ choicesError }}</p>
          <el-button round @click="loadChoices(canteenId ?? undefined)">重新加载商家</el-button>
        </div>
        <label class="field">
          <span>想吃的菜</span>
          <el-input v-model="dishName" maxlength="80" placeholder="例如：黑椒鸡腿饭" :disabled="sending" />
        </label>
        <label class="field">
          <span>补充说明（选填）</span>
          <el-input v-model="note" type="textarea" :rows="3" maxlength="240" show-word-limit
            placeholder="可以写下想要的口味或搭配" :disabled="sending" />
        </label>
        <p v-if="submitError" class="alert" role="alert">{{ submitError }}</p>
        <el-button type="primary" round class="primary" native-type="submit" :loading="sending"
          :disabled="stallId === null || !dishName.trim() || loading">
          发送给商家
        </el-button>
      </form>
    </section>

    <section class="panel" aria-labelledby="wish-list-title" :aria-busy="loading">
      <div class="panel-heading">
        <h2 id="wish-list-title">{{ staff ? '本店收到的心愿' : '提交记录' }}</h2>
        <span v-if="wishList.length" class="count-badge">{{ wishList.length }}</span>
      </div>
      <p v-if="listError" class="alert" role="alert">{{ listError }}</p>
      <el-skeleton v-if="loading && !wishList.length" :rows="3" animated />
      <ul v-else-if="wishList.length" class="wish-list">
        <li v-for="wish in wishList" :key="wish.id" class="wish-item">
          <div class="wish-item-top">
            <h3>{{ wish.dishName }}</h3>
            <time :datetime="wish.createdAt" class="muted">{{ dateFormat.format(new Date(wish.createdAt)) }}</time>
          </div>
          <p v-if="!staff" class="muted">{{ wish.canteenName }} · {{ wish.floorNumber }} 楼 · {{ wish.stallName }}</p>
          <p v-if="wish.note" class="wish-note">{{ wish.note }}</p>
        </li>
      </ul>
      <el-empty v-else-if="!listError" :description="staff ? '本店暂未收到菜品心愿' : '还没有提交过心愿'" />
    </section>
  </div>
</template>

<style scoped>
.refresh-icon { margin-right: .35rem; }
.wishes-layout { display: grid; grid-template-columns: minmax(16rem, .95fr) minmax(0, 1.25fr); gap: 1rem; align-items: start; }
.wishes-layout--staff { grid-template-columns: minmax(0, 1fr); }
.wish-list { display: grid; gap: .8rem; padding: 0; margin: 0; list-style: none; }
.wish-item { display: grid; gap: .35rem; padding: .8rem 0 0; border-top: 1px solid var(--line); }
.wish-item-top { display: flex; gap: .25rem .8rem; justify-content: space-between; flex-wrap: wrap; align-items: baseline; }
.wish-item h3 { font-size: 1rem; overflow-wrap: anywhere; }
.wish-item .muted { font-size: .82rem; }
.wish-note { margin-top: .15rem; white-space: pre-wrap; overflow-wrap: anywhere; }

@media (max-width: 720px) {
  .wishes-layout { grid-template-columns: minmax(0, 1fr); }
}
</style>
