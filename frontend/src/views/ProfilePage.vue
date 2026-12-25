<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, errorMessage, json } from '../api'
import { accountRoleLabel, type AccountRole } from '../session'

interface AccountProfile {
  username: string
  role: AccountRole
  displayName: string | null
  contactInfo: string | null
}

const profile = ref<AccountProfile | null>(null)
const displayName = ref('')
const contactInfo = ref('')
const loading = ref(false)
const saving = ref(false)
const errorText = ref('')
const name = computed(() => displayName.value.trim())
const contact = computed(() => contactInfo.value.trim() || null)
const changed = computed(() => name.value !== (profile.value?.displayName ?? '')
  || contact.value !== (profile.value?.contactInfo ?? null))

function fill(profileData: AccountProfile) {
  profile.value = profileData
  displayName.value = profileData.displayName ?? ''
  contactInfo.value = profileData.contactInfo ?? ''
}

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    fill(await api<AccountProfile>('/auth/profile'))
  } catch (error) {
    errorText.value = errorMessage(error, '个人资料加载失败，请重试。')
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!profile.value || !name.value || !changed.value || saving.value) return
  saving.value = true
  errorText.value = ''
  try {
    fill(await api<AccountProfile>('/auth/profile', json('PUT', {
      displayName: name.value,
      contactInfo: contact.value,
    })))
    ElMessage.success('个人资料已保存。')
  } catch (error) {
    errorText.value = errorMessage(error, '保存失败，请检查资料后重试。')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="page-heading">
    <div>
      <h1>个人资料</h1>
      <p class="subheading">填写或更新你的显示姓名和联系信息。</p>
    </div>
  </section>

  <section class="panel profile-panel" aria-label="个人资料表单" :aria-busy="loading || saving">
    <el-skeleton v-if="loading" :rows="4" animated />
    <template v-else>
      <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
      <el-button v-if="!profile" round @click="load">重新加载</el-button>
      <form v-else class="form" @submit.prevent="save">
        <dl class="profile-account">
          <div><dt>登录账号</dt><dd>{{ profile.username }}</dd></div>
          <div><dt>账号类型</dt><dd>{{ accountRoleLabel[profile.role] }}</dd></div>
        </dl>
        <label class="field">
          <span>显示姓名</span>
          <el-input v-model="displayName" maxlength="40" placeholder="填写姓名或称呼" :disabled="saving" />
        </label>
        <label class="field">
          <span>联系信息（选填）</span>
          <el-input v-model="contactInfo" maxlength="80" placeholder="例如邮箱或电话号码" :disabled="saving" />
        </label>
        <p class="muted profile-help">联系信息仅在你自己的资料页显示。</p>
        <el-button class="primary" round type="primary" native-type="submit" :loading="saving"
          :disabled="!name || !changed">保存资料</el-button>
      </form>
    </template>
  </section>
</template>

<style scoped>
.profile-panel { max-width: 38rem; }
.profile-account { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: .9rem; margin: 0; padding-bottom: .9rem; border-bottom: 1px solid var(--line); }
.profile-account dt, .profile-help { color: #665b54; font-size: .85rem; }
.profile-account dd { margin: .2rem 0 0; font-weight: 700; overflow-wrap: anywhere; }
</style>
