<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { OfficeBuilding, Plus, Refresh, Search, Shop, User } from '@element-plus/icons-vue'
import { api, ApiError, errorMessage, json } from '../api'
import type { Canteen, Stall } from '../catalog'
import { accountRoleLabel, type AccountRole } from '../session'

type CatalogSection = 'canteens' | 'stalls'
type Section = CatalogSection | 'accounts'
type AdminStall = Omit<Stall, 'waitingDiners'>

interface AccountRow {
  id: number
  username: string
  role: AccountRole
  enabled: boolean
  stallName: string | null
  canteenName: string | null
  floorNumber: number | null
  stallArchived: boolean
}

type Editor =
  | { kind: 'canteens'; id: number | null; name: string }
  | { kind: 'stalls'; id: number | null; name: string; canteenId: number | null; floorNumber: number | null }
  | { kind: 'accounts'; username: string; password: string; role: 'DINER' | 'STAFF'; stallId: number | null }

const sections = [
  { key: 'canteens', label: '食堂', action: '新增食堂', icon: OfficeBuilding },
  { key: 'stalls', label: '商家', action: '新增商家', icon: Shop },
  { key: 'accounts', label: '账号', action: '开通账号', icon: User },
] as const

const section = ref<Section>('canteens')
const canteens = ref<Canteen[]>([])
const stalls = ref<AdminStall[]>([])
const accounts = ref<AccountRow[]>([])
const search = ref('')
const page = ref(1)
const pageSize = 12
const offset = computed(() => (page.value - 1) * pageSize)
const selection = computed(() => sections.find(item => item.key === section.value)!)
const loading = ref(false)
const loadError = ref('')
const saving = ref(false)
const deleting = ref<{ kind: CatalogSection; id: number } | null>(null)
const changingAccount = ref<number | null>(null)
const editor = ref<Editor | null>(null)
const editorOpen = ref(false)
const editorError = ref('')
const term = computed(() => search.value.trim().toLowerCase())

function matches(text: string) {
  return text.toLowerCase().includes(term.value)
}

const matchingCanteens = computed(() => canteens.value.filter(item => matches(item.name)))
const matchingStalls = computed(() => stalls.value.filter(item => matches(item.canteenName + ' ' + item.name + ' ' + item.floorNumber + '楼')))
const matchingAccounts = computed(() => accounts.value.filter(item => matches(
  [item.username, accountRoleLabel[item.role], item.canteenName, item.stallName].filter(Boolean).join(' '),
)))
const total = computed(() => section.value === 'canteens' ? matchingCanteens.value.length
  : section.value === 'stalls' ? matchingStalls.value.length : matchingAccounts.value.length)

watch([section, search], () => { page.value = 1 })
watch(total, count => { page.value = Math.min(page.value, Math.max(1, Math.ceil(count / pageSize))) })

const editorTitle = computed(() => {
  const current = editor.value
  if (!current) return ''
  if (current.kind === 'accounts') return '开通账号'
  return (current.id === null ? '新增' : '编辑') + (current.kind === 'canteens' ? '食堂' : '商家')
})

const canSave = computed(() => {
  const current = editor.value
  if (!current || saving.value) return false
  if (current.kind === 'canteens') return !!current.name.trim()
  if (current.kind === 'stalls') {
    return !!current.name.trim() && current.canteenId !== null
      && current.floorNumber !== null && Number.isInteger(current.floorNumber)
      && current.floorNumber >= 1 && current.floorNumber <= 32767
  }
  return !!current.username.trim() && !!current.password.trim() && current.password.length >= 12
    && new TextEncoder().encode(current.password).length <= 72
    && (current.role === 'DINER' || current.stallId !== null)
})

async function load() {
  if (loading.value) return
  loading.value = true
  loadError.value = ''
  try {
    const [catalog, accountRows] = await Promise.all([
      api<{ canteens: Canteen[]; stalls: AdminStall[] }>('/admin/catalog'),
      api<AccountRow[]>('/admin/accounts'),
    ])
    canteens.value = catalog.canteens
    stalls.value = catalog.stalls
    accounts.value = accountRows
  } catch (error) {
    loadError.value = errorMessage(error, '校级管理数据加载失败。')
  } finally {
    loading.value = false
  }
}

function openEditor(value: Editor) {
  editor.value = value
  editorError.value = ''
  editorOpen.value = true
}

function openCreate() {
  if (section.value === 'canteens') openEditor({ kind: 'canteens', id: null, name: '' })
  else if (section.value === 'stalls') {
    openEditor({ kind: 'stalls', id: null, name: '', canteenId: canteens.value[0]?.id ?? null, floorNumber: 1 })
  } else openEditor({ kind: 'accounts', username: '', password: '', role: 'DINER', stallId: null })
}

function forgetEditor() {
  if (!editorOpen.value) editor.value = null
}

function saveError(error: unknown) {
  return error instanceof ApiError && error.status === 400 && error.message
    ? error.message : errorMessage(error, '保存失败，请检查填写内容。')
}

async function save() {
  const current = editor.value
  if (!current || !canSave.value) return
  saving.value = true
  editorError.value = ''
  try {
    if (current.kind === 'accounts') {
      await api('/admin/accounts', json('POST', {
        username: current.username.trim(), password: current.password, role: current.role,
        stallId: current.role === 'STAFF' ? current.stallId : null,
      }))
      current.password = ''
    } else {
      const path = '/admin/catalog/' + current.kind + (current.id === null ? '' : '/' + current.id)
      const name = current.name.trim()
      const body = current.kind === 'canteens' ? { name } : { name, canteenId: current.canteenId, floorNumber: current.floorNumber }
      await api(path, json(current.id === null ? 'POST' : 'PUT', body))
    }
    editorOpen.value = false
    ElMessage.success(current.kind === 'accounts' ? '账号已开通。' : '已保存。')
    await load()
  } catch (error) {
    editorError.value = saveError(error)
  } finally {
    saving.value = false
  }
}

async function deleteCatalogEntry(kind: CatalogSection, item: Canteen | AdminStall) {
  if (loading.value || deleting.value !== null) return
  if (kind === 'canteens' && stalls.value.some(stall => stall.canteenId === item.id)) {
    ElMessage.warning('请先在「商家」中将该食堂的商家迁移到其他食堂。')
    return
  }

  const label = kind === 'canteens' ? '食堂' : '商家'
  const consequence = kind === 'stalls' ? '历史订单会保留，关联的商家账号将停用。' : '删除后无法撤销。'
  deleting.value = { kind, id: item.id }
  try {
    const confirmed = await ElMessageBox.confirm(`确认删除「${item.name}」？${consequence}`, `删除${label}`, {
      confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning', closeOnClickModal: false,
    }).catch(() => false)
    if (!confirmed) return

    await api(`/admin/catalog/${kind}/${item.id}`, { method: 'DELETE' })
    if (kind === 'canteens') canteens.value = canteens.value.filter(canteen => canteen.id !== item.id)
    else stalls.value = stalls.value.filter(stall => stall.id !== item.id)
    ElMessage.success(`${label}已删除。`)
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, `${label}删除失败，请重试。`))
  } finally {
    deleting.value = null
  }
}

async function toggleAccount(account: AccountRow) {
  if (changingAccount.value !== null || account.role === 'ADMIN') return
  if (account.enabled) {
    try {
      await ElMessageBox.confirm('该账号当前登录的会话将失效。', '停用 ' + account.username, {
        confirmButtonText: '确认停用', cancelButtonText: '取消', type: 'warning', closeOnClickModal: false,
      })
    } catch { return }
  }
  changingAccount.value = account.id
  try {
    await api('/admin/accounts/' + account.id + '/enabled', json('PATCH', { enabled: !account.enabled }))
    ElMessage.success(account.enabled ? '账号已停用。' : '账号已恢复。')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '账号状态更新失败。'))
  } finally {
    changingAccount.value = null
  }
}

function stallLabel(item: AdminStall) {
  return item.canteenName + ' · ' + item.floorNumber + ' 楼 · ' + item.name
}

onMounted(load)
</script>

<template>
  <section class="page-heading">
    <h1>校级管理</h1>
    <el-button round :loading="loading" :disabled="deleting !== null" @click="load">
      <el-icon class="admin-button-icon" aria-hidden="true"><Refresh /></el-icon>刷新
    </el-button>
  </section>
  <p v-if="loadError" class="alert" role="alert">{{ loadError }}</p>

  <div class="admin-layout">
    <nav class="admin-nav" aria-label="管理分类">
      <button v-for="item in sections" :key="item.key" type="button" :aria-pressed="item.key === section"
        @click="section = item.key; search = ''">
        <el-icon aria-hidden="true"><component :is="item.icon" /></el-icon>
        {{ item.label }}
      </button>
    </nav>

    <section class="panel admin-panel" aria-labelledby="admin-list-title" :aria-busy="loading">
      <div class="panel-heading admin-list-heading">
        <h2 id="admin-list-title">{{ selection.label }}管理</h2>
        <el-button type="primary" round :disabled="loading || deleting !== null || !!loadError || (section === 'stalls' && !canteens.length)"
          @click="openCreate">
          <el-icon class="admin-button-icon" aria-hidden="true"><Plus /></el-icon>{{ selection.action }}
        </el-button>
      </div>
      <el-input v-model="search" clearable :placeholder="'搜索' + selection.label" :aria-label="'搜索' + selection.label">
        <template #prefix><el-icon aria-hidden="true"><Search /></el-icon></template>
      </el-input>

      <el-skeleton v-if="loading && !total" :rows="4" animated class="admin-list" />
      <el-empty v-else-if="!total && !loadError" :description="search.trim() ? '没有匹配的结果' : '暂无' + selection.label" />
      <ul v-else-if="section === 'canteens'" class="admin-list">
        <li v-for="item in matchingCanteens.slice(offset, offset + pageSize)" :key="item.id" class="admin-row">
          <strong>{{ item.name }}</strong>
          <div class="admin-row-actions">
            <el-button round size="small" :disabled="loading || deleting !== null"
              @click="openEditor({ kind: 'canteens', id: item.id, name: item.name })">编辑食堂</el-button>
            <el-button type="danger" plain round size="small" :loading="deleting?.kind === 'canteens' && deleting.id === item.id"
              :disabled="loading || deleting !== null" @click="deleteCatalogEntry('canteens', item)">删除食堂</el-button>
          </div>
        </li>
      </ul>
      <ul v-else-if="section === 'stalls'" class="admin-list">
        <li v-for="item in matchingStalls.slice(offset, offset + pageSize)" :key="item.id" class="admin-row">
          <div class="admin-row-content">
            <strong>{{ item.name }}</strong>
            <span class="admin-meta">{{ item.canteenName }} · {{ item.floorNumber }} 楼 · {{ item.acceptingOrders ? '可接单' : '暂停接单' }}</span>
          </div>
          <div class="admin-row-actions">
            <el-button round size="small" :disabled="loading || deleting !== null"
              @click="openEditor({ kind: 'stalls', id: item.id, name: item.name, canteenId: item.canteenId, floorNumber: item.floorNumber })">
              编辑商家
            </el-button>
            <el-button type="danger" plain round size="small" :loading="deleting?.kind === 'stalls' && deleting.id === item.id"
              :disabled="loading || deleting !== null" @click="deleteCatalogEntry('stalls', item)">删除商家</el-button>
          </div>
        </li>
      </ul>
      <ul v-else class="admin-list">
        <li v-for="account in matchingAccounts.slice(offset, offset + pageSize)" :key="account.id" class="admin-row">
          <div class="admin-row-content">
            <strong>{{ account.username }}</strong>
            <span class="admin-meta">{{ accountRoleLabel[account.role] }}<template v-if="account.stallName">
              · {{ account.canteenName }} · {{ account.floorNumber }} 楼 · {{ account.stallName }}</template></span>
          </div>
          <div class="admin-row-actions">
            <el-tag :type="account.enabled ? 'success' : 'info'">{{ account.stallArchived ? '商家已删除' : account.enabled ? '启用' : '停用' }}</el-tag>
            <el-button v-if="account.role !== 'ADMIN' && !account.stallArchived" round size="small" :loading="changingAccount === account.id"
              :disabled="loading || changingAccount !== null" @click="toggleAccount(account)">
              {{ account.enabled ? '停用账号' : '恢复账号' }}
            </el-button>
          </div>
        </li>
      </ul>
      <el-pagination v-if="total > pageSize" v-model:current-page="page" class="admin-pagination"
        :page-size="pageSize" :pager-count="5" :total="total" layout="prev, pager, next" />
    </section>
  </div>

  <el-dialog v-if="editor" v-model="editorOpen" :title="editorTitle" width="min(32rem, calc(100vw - 2rem))"
    append-to-body align-center :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving"
    @closed="forgetEditor">
    <form class="form" @submit.prevent="save">
      <template v-if="editor.kind === 'accounts'">
        <label class="field">
          <span>登录账号</span>
          <el-input v-model="editor.username" maxlength="64" :disabled="saving" autocomplete="off" />
        </label>
        <label class="field">
          <span>初始密码</span>
          <el-input v-model="editor.password" type="password" show-password autocomplete="new-password"
            maxlength="72" placeholder="至少 12 个字符" :disabled="saving" />
        </label>
        <label class="field">
          <span>账号类型</span>
          <el-select v-model="editor.role" aria-label="账号类型" :disabled="saving">
            <el-option label="师生" value="DINER" />
            <el-option label="食堂工作人员" value="STAFF" />
          </el-select>
        </label>
        <label v-if="editor.role === 'STAFF'" class="field">
          <span>绑定商家</span>
          <el-select v-model="editor.stallId" aria-label="绑定商家" :disabled="saving" filterable placeholder="选择商家">
            <el-option v-for="item in stalls" :key="item.id" :label="stallLabel(item)" :value="item.id" />
          </el-select>
        </label>
      </template>
      <template v-else>
        <label class="field">
          <span>{{ editor.kind === 'canteens' ? '食堂名称' : '商家名称' }}</span>
          <el-input v-model="editor.name" maxlength="80" :disabled="saving" />
        </label>
        <template v-if="editor.kind === 'stalls'">
          <label class="field">
            <span>所属食堂</span>
            <el-select v-model="editor.canteenId" aria-label="所属食堂" :disabled="saving">
              <el-option v-for="item in canteens" :key="item.id" :label="item.name" :value="item.id" />
            </el-select>
          </label>
          <label class="field">
            <span>楼层</span>
            <el-input-number v-model="editor.floorNumber" aria-label="楼层" :min="1" :max="32767" :precision="0" :disabled="saving" />
          </label>
        </template>
      </template>
      <p v-if="editorError" class="alert" role="alert">{{ editorError }}</p>
      <el-button class="primary" type="primary" round native-type="submit" :disabled="!canSave" :loading="saving">
        {{ editor.kind === 'accounts' ? '确认开通' : '保存' }}
      </el-button>
    </form>
  </el-dialog>
</template>

<style scoped>
.admin-layout { display: grid; grid-template-columns: 10rem minmax(0, 1fr); align-items: start; gap: 1rem; }
.admin-nav { display: grid; gap: .35rem; }
.admin-nav button { display: flex; align-items: center; gap: .65rem; min-height: 2.7rem; padding: .45rem .7rem; text-align: left; border: 1px solid transparent; border-radius: .65rem; background: transparent; color: var(--ink); font-weight: 650; }
.admin-nav button:hover { background: var(--surface); }
.admin-nav button[aria-pressed='true'] { border-color: #e8c8bc; background: var(--brand-soft); color: var(--brand-strong); }
.admin-button-icon { margin-right: .35rem; }
.admin-list-heading { flex-wrap: wrap; }
.admin-list { list-style: none; display: grid; margin: .7rem 0 0; padding: 0; }
.admin-row { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: .35rem .75rem; min-height: 3.1rem; padding: .65rem 0; border-bottom: 1px solid var(--line); }
.admin-row-content { display: grid; gap: .25rem; min-width: 0; }
.admin-row strong, .admin-meta { overflow-wrap: anywhere; }
.admin-meta { color: var(--muted); font-size: .83rem; }
.admin-row-actions { display: flex; align-items: center; gap: .45rem; }
.admin-pagination { justify-content: flex-end; margin-top: .8rem; }
@media (max-width: 740px) {
  .admin-layout { grid-template-columns: minmax(0, 1fr); gap: .65rem; }
  .admin-nav { display: flex; flex-wrap: wrap; }
  .admin-nav button { min-height: 2.35rem; }
}
</style>
