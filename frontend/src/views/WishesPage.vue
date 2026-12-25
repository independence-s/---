<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import type { Canteen, Stall } from '../catalog'

type WishStatus = 'SUBMITTED' | 'REVIEWING' | 'ACCEPTED' | 'LIVE' | 'DECLINED'
type Tab = 'wall' | 'mine'

interface Wish {
  id: number
  stallId: number
  canteenName: string
  floorNumber: number
  stallName: string
  dishName: string
  note: string | null
  createdAt: string
  status: WishStatus
  statusNote: string | null
  onWall: boolean
  votes: number
  own: boolean
  voted: boolean
}

const statusLabels: Record<WishStatus, string> = {
  SUBMITTED: '待查看', REVIEWING: '评估中', ACCEPTED: '已采纳', LIVE: '已上线', DECLINED: '暂不考虑',
}
const nextStatuses: Record<WishStatus, WishStatus[]> = {
  SUBMITTED: ['REVIEWING'], REVIEWING: ['ACCEPTED', 'DECLINED'], ACCEPTED: ['LIVE', 'DECLINED'],
  LIVE: [], DECLINED: [],
}
const { staff } = defineProps<{ staff: boolean }>()
const route = useRoute()
const tab = ref<Tab>(!staff && route.query.stall ? 'wall' : 'mine')
const wishList = ref<Wish[]>([])
const loading = ref(false)
const listError = ref('')
const sortBy = ref<'votes' | 'newest'>('votes')
const statusFilter = ref<WishStatus | 'ALL'>('ALL')
let listRequest: AbortController | undefined

const canteens = ref<Canteen[]>([])
const stalls = ref<Stall[]>([])
const canteenId = ref<number | null>(null)
const stallId = ref<number | null>(null)
const loadingChoices = ref(false)
const choicesError = ref('')
const selectedStall = computed(() => stalls.value.find(stall => stall.id === stallId.value))

const dishName = ref('')
const note = ref('')
const publishNote = ref(false)
const sending = ref(false)
const submitError = ref('')
const voting = ref<number | null>(null)

const updatingWish = ref<Wish | null>(null)
const statusDialog = ref(false)
const nextStatus = ref<WishStatus | null>(null)
const statusNote = ref('')
const savingStatus = ref(false)
const statusError = ref('')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' })

const visibleWishes = computed(() => wishList.value
  .filter(wish => !staff || statusFilter.value === 'ALL' || wish.status === statusFilter.value)
  .sort((first, second) => (!staff && tab.value === 'mine') || sortBy.value === 'newest'
    ? second.id - first.id
    : second.votes - first.votes || second.id - first.id))

function titleKey(name: string) {
  return name.replace(/\s+/gu, '').toLowerCase()
}

const matchingWish = computed(() => {
  const title = titleKey(dishName.value)
  if (!title || staff || tab.value !== 'wall') return undefined
  return wishList.value.find(wish => nextStatuses[wish.status].length && titleKey(wish.dishName) === title)
})

async function loadWishes() {
  listRequest?.abort()
  listError.value = ''
  if (!staff && tab.value === 'wall' && stallId.value === null) {
    loading.value = false
    return
  }
  listRequest = new AbortController()
  const signal = listRequest.signal
  const endpoint = staff ? '/staff/wishes' : tab.value === 'mine' ? '/wishes' : '/wishes/wall?stallId=' + stallId.value
  loading.value = true
  try {
    const result = await api<Wish[]>(endpoint, { signal })
    if (!signal.aborted) wishList.value = result
  } catch (error) {
    if (!signal.aborted) listError.value = errorMessage(error, '心愿加载失败，请重试。')
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

async function loadChoices(preferredCanteen?: number, preferredStall?: number) {
  if (loadingChoices.value) return
  loadingChoices.value = true
  choicesError.value = ''
  submitError.value = ''
  stalls.value = []
  stallId.value = null
  try {
    if (!canteens.value.length) canteens.value = await api<Canteen[]>('/catalog/canteens')
    const selected = canteens.value.find(canteen => canteen.id === preferredCanteen) ?? canteens.value[0]
    canteenId.value = selected?.id ?? null
    if (selected) {
      stalls.value = await api<Stall[]>('/catalog/canteens/' + selected.id + '/stalls')
      stallId.value = (stalls.value.find(stall => stall.id === preferredStall) ?? stalls.value[0])?.id ?? null
    }
  } catch (error) {
    choicesError.value = errorMessage(error, '商家加载失败，请重试。')
  } finally {
    loadingChoices.value = false
  }
}

function selectTab(next: Tab) {
  tab.value = next
  if (next === 'wall' && canteenId.value === null) {
    void loadChoices(Number(route.query.canteen), Number(route.query.stall))
  }
}

async function submitWish() {
  if (staff || stallId.value === null || !titleKey(dishName.value) || matchingWish.value || sending.value || loading.value) return
  sending.value = true
  submitError.value = ''
  try {
    await api('/wishes', json('POST', {
      stallId: stallId.value,
      dishName: dishName.value.trim(),
      note: note.value.trim() || null,
      publishOnWall: true,
      publishNote: publishNote.value && !!note.value.trim(),
    }))
    dishName.value = ''
    note.value = ''
    publishNote.value = false
    ElMessage.success('心愿已发布，已为你记上一票。')
    await loadWishes()
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await loadWishes()
    submitError.value = errorMessage(error, '心愿提交失败，请重试。')
  } finally {
    sending.value = false
  }
}

async function toggleVote(wish: Wish) {
  if (staff || voting.value !== null || loading.value) return
  voting.value = wish.id
  try {
    await api('/wishes/' + wish.id + '/vote', { method: wish.voted ? 'DELETE' : 'PUT' })
    await loadWishes()
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) await loadWishes()
    ElMessage.error(errorMessage(error, '支持操作未完成，请重试。'))
  } finally {
    voting.value = null
  }
}

function openStatus(wish: Wish) {
  updatingWish.value = wish
  nextStatus.value = nextStatuses[wish.status][0] ?? null
  statusNote.value = wish.statusNote ?? ''
  statusError.value = ''
  statusDialog.value = true
}

async function saveStatus() {
  const wish = updatingWish.value
  if (!wish || !nextStatus.value || savingStatus.value) return
  savingStatus.value = true
  statusError.value = ''
  try {
    await api('/staff/wishes/' + wish.id + '/status', json('PATCH', {
      previous: wish.status, next: nextStatus.value, note: statusNote.value.trim() || null,
    }))
    statusDialog.value = false
    ElMessage.success('心愿进度已更新。')
    await loadWishes()
  } catch (error) {
    const message = errorMessage(error, '更新进度失败，请重试。')
    if (error instanceof ApiError && (error.status === 404 || error.status === 409)) {
      statusDialog.value = false
      await loadWishes()
      ElMessage.error(message)
    } else {
      statusError.value = message
    }
  } finally {
    savingStatus.value = false
  }
}

watch([tab, stallId], () => {
  wishList.value = []
  void loadWishes()
}, { immediate: true })
watch(() => route.query.stall, (stall) => {
  if (staff || route.name !== 'wishes') return
  if (stall) {
    tab.value = 'wall'
    void loadChoices(Number(route.query.canteen), Number(stall))
  } else {
    tab.value = 'mine'
  }
})
onMounted(() => {
  if (!staff && tab.value === 'wall') void loadChoices(Number(route.query.canteen), Number(route.query.stall))
})
onUnmounted(() => listRequest?.abort())
</script>

<template>
  <section class="page-heading">
    <div>
      <h1>菜品心愿</h1>
      <p v-if="staff" class="subheading">查看本店心愿，更新处理进度。</p>
    </div>
    <el-button v-if="staff || tab === 'mine' || stallId !== null" round :loading="loading" :disabled="sending"
      @click="loadWishes">
      <el-icon aria-hidden="true" class="refresh-icon"><Refresh /></el-icon>刷新
    </el-button>
  </section>

  <div v-if="!staff" class="wish-tabs" role="group" aria-label="心愿视图">
    <button type="button" :aria-pressed="tab === 'wall'" @click="selectTab('wall')">本店心愿</button>
    <button type="button" :aria-pressed="tab === 'mine'" @click="selectTab('mine')">我的心愿</button>
  </div>

  <section v-if="!staff && tab === 'wall'" class="wish-location" aria-label="选择心愿墙">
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
        aria-label="商家" placeholder="选择商家" @change="submitError = ''">
        <el-option v-for="stall in stalls" :key="stall.id" :label="stall.floorNumber + ' 楼 · ' + stall.name" :value="stall.id" />
      </el-select>
    </label>
    <div v-if="choicesError" class="wish-location-error">
      <p class="alert" role="alert">{{ choicesError }}</p>
      <el-button round @click="loadChoices(canteenId ?? undefined)">重新加载商家</el-button>
    </div>
  </section>

  <div class="wishes-layout" :class="{ 'wishes-layout--wall': !staff && tab === 'wall' && selectedStall }">
    <section class="panel" aria-labelledby="wish-list-title" :aria-busy="loading">
      <div class="panel-heading wish-list-head">
        <h2 id="wish-list-title">{{ staff ? '本店收到的心愿' : tab === 'mine' ? '我提交或支持的心愿' : selectedStall?.name ?? '心愿墙' }}</h2>
        <div v-if="staff || tab === 'wall'" class="wish-filters">
          <select v-if="staff" v-model="statusFilter" aria-label="筛选处理状态">
            <option value="ALL">全部状态</option>
            <option v-for="(label, status) in statusLabels" :key="status" :value="status">{{ label }}</option>
          </select>
          <select v-model="sortBy" aria-label="心愿排序">
            <option value="votes">支持最多</option>
            <option value="newest">最新发布</option>
          </select>
        </div>
      </div>
      <p v-if="listError" class="alert" role="alert">{{ listError }}</p>
      <el-skeleton v-if="(loading || loadingChoices) && !wishList.length" :rows="3" animated />
      <ul v-else-if="visibleWishes.length" class="wish-list">
        <li v-for="wish in visibleWishes" :key="wish.id" class="wish-item">
          <div class="wish-item-top">
            <h3>{{ wish.dishName }}</h3>
            <el-tag round effect="light" :type="wish.status === 'LIVE' || wish.status === 'ACCEPTED' ? 'success' : wish.status === 'DECLINED' ? 'info' : 'warning'">
              {{ statusLabels[wish.status] }}
            </el-tag>
          </div>
          <p v-if="!staff && tab === 'mine'" class="wish-meta">
            {{ wish.canteenName }} · {{ wish.floorNumber }} 楼 · {{ wish.stallName }}
            <span v-if="wish.own"> · 我提交的</span>
            <span v-else> · 我支持的</span>
          </p>
          <p v-if="wish.note" class="wish-note">{{ wish.note }}</p>
          <p v-if="wish.statusNote" class="wish-response"><strong>商家回复</strong> {{ wish.statusNote }}</p>
          <div class="wish-item-actions">
            <span v-if="wish.onWall" class="wish-support">{{ wish.votes }} 人支持</span>
            <span v-else class="wish-meta">仅商家可见</span>
            <time :datetime="wish.createdAt" class="wish-meta">{{ dateFormat.format(new Date(wish.createdAt)) }}</time>
            <el-button v-if="staff && nextStatuses[wish.status].length" size="small" round
              :disabled="loading" @click="openStatus(wish)">更新进度</el-button>
            <el-button v-if="!staff && wish.onWall && (nextStatuses[wish.status].length || wish.voted)"
              size="small" round :type="wish.voted ? 'default' : 'primary'" :loading="voting === wish.id"
              :disabled="voting !== null && voting !== wish.id || loading" @click="toggleVote(wish)">
              {{ wish.voted ? '取消支持' : '我也想吃 +1' }}
            </el-button>
          </div>
        </li>
      </ul>
      <el-empty v-else-if="!listError"
        :description="staff ? (wishList.length ? '此状态暂无心愿' : '本店暂未收到菜品心愿')
          : tab === 'mine' ? '还没有提交或支持过心愿' : selectedStall ? '这家店还没有心愿' : '选择商家后查看心愿'" />
    </section>

    <section v-if="!staff && tab === 'wall' && selectedStall" class="panel" aria-labelledby="wish-form-title">
      <div class="panel-heading"><h2 id="wish-form-title">给这家店许愿</h2></div>
      <form class="form" @submit.prevent="submitWish">
        <label class="field">
          <span>想吃的菜</span>
          <el-input v-model="dishName" maxlength="80" placeholder="例如：番茄肥牛面" :disabled="sending"
            @input="submitError = ''" />
        </label>
        <div v-if="matchingWish" class="wish-existing" role="status">
          <span>已有「{{ matchingWish.dishName }}」，{{ matchingWish.votes }} 人支持。</span>
          <el-button v-if="!matchingWish.voted" size="small" round :loading="voting === matchingWish.id"
            :disabled="voting !== null && voting !== matchingWish.id || loading"
            @click="toggleVote(matchingWish)">我也想吃 +1</el-button>
        </div>
        <label class="field">
          <span>补充说明（选填）</span>
          <el-input v-model="note" type="textarea" :rows="3" maxlength="240" show-word-limit
            placeholder="可以写下想要的口味、搭配或份量" :disabled="sending" />
        </label>
        <el-checkbox v-model="publishNote" :disabled="sending || !note.trim()">在心愿墙公开补充说明</el-checkbox>
        <p class="wish-meta">菜名会显示在本店心愿墙，发布后自动计入你的一票。</p>
        <p v-if="submitError" class="alert" role="alert">{{ submitError }}</p>
        <el-button type="primary" round class="primary" native-type="submit" :loading="sending"
          :disabled="!titleKey(dishName) || !!matchingWish || loading">发布心愿</el-button>
      </form>
    </section>
  </div>

  <el-dialog v-if="staff" v-model="statusDialog" title="更新心愿进度" width="min(30rem, calc(100vw - 2rem))"
    append-to-body align-center :show-close="!savingStatus" :close-on-click-modal="false" :close-on-press-escape="!savingStatus">
    <form v-if="updatingWish" class="form" @submit.prevent="saveStatus">
      <strong>{{ updatingWish.dishName }}</strong>
      <label class="field">
        <span>处理状态</span>
        <el-select v-model="nextStatus" aria-label="处理状态" :disabled="savingStatus">
          <el-option v-for="status in nextStatuses[updatingWish.status]" :key="status" :value="status" :label="statusLabels[status]" />
        </el-select>
      </label>
      <label class="field">
        <span>给学生的回复（选填）</span>
        <el-input v-model="statusNote" type="textarea" :rows="3" maxlength="240" show-word-limit
          placeholder="例如：下周三起可在菜单点单" :disabled="savingStatus" />
      </label>
      <p v-if="statusError" class="alert" role="alert">{{ statusError }}</p>
      <el-button type="primary" round class="primary" native-type="submit" :disabled="!nextStatus" :loading="savingStatus">
        保存进度
      </el-button>
    </form>
  </el-dialog>
</template>

<style scoped>
.refresh-icon { margin-right: .35rem; }
.wish-tabs, .wish-location, .wish-filters { display: flex; flex-wrap: wrap; gap: .6rem; }
.wish-tabs { margin-bottom: 1rem; }
.wish-tabs button { padding: .55rem .9rem; border: 1px solid var(--line); border-radius: 999px; background: var(--surface); color: var(--ink); }
.wish-tabs button[aria-pressed='true'] { border-color: var(--brand); background: var(--brand-soft); color: var(--brand-strong); font-weight: 750; }
.wish-location { align-items: end; margin-bottom: 1rem; gap: .7rem 1.1rem; }
.wish-location .field { flex: 0 1 15rem; }
.wish-location-error { flex: 1 0 100%; }
.wishes-layout { display: grid; grid-template-columns: minmax(0, 1fr); gap: 1rem; align-items: start; }
.wishes-layout--wall { grid-template-columns: minmax(0, 1.3fr) minmax(17rem, .85fr); }
.wish-list-head { flex-wrap: wrap; }
.wish-filters select { min-height: 2rem; padding: .2rem .45rem; border: 1px solid var(--line); border-radius: .45rem; background: var(--surface); color: var(--ink); font-size: .85rem; }
.wish-list { display: grid; gap: .85rem; padding: 0; margin: 0; list-style: none; }
.wish-item { display: grid; gap: .5rem; padding: .85rem 0 0; border-top: 1px solid var(--line); }
.wish-item-top, .wish-item-actions { display: flex; flex-wrap: wrap; align-items: center; gap: .45rem .7rem; }
.wish-item-top { justify-content: space-between; }
.wish-item h3, .wish-note, .wish-response { overflow-wrap: anywhere; }
.wish-item h3 { font-size: 1.05rem; }
.wish-note, .wish-response { white-space: pre-wrap; }
.wish-response, .wish-existing { border-radius: .6rem; padding: .6rem .7rem; background: var(--brand-soft); color: var(--brand-strong); font-size: .88rem; }
.wish-existing { display: flex; flex-wrap: wrap; gap: .45rem; align-items: center; justify-content: space-between; }
.wish-meta { color: #665b54; font-size: .82rem; }
.wish-support { color: var(--brand-strong); font-weight: 750; font-size: .85rem; }
.wish-item-actions .el-button { margin-left: auto; }

@media (max-width: 720px) {
  .wishes-layout--wall { grid-template-columns: minmax(0, 1fr); }
  .wish-location .field { flex: 1 1 8rem; min-width: 0; }
}
</style>
