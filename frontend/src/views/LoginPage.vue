<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, errorMessage } from '../api'
import { signIn } from '../session'

const router = useRouter()
const username = ref('')
const password = ref('')
const errorText = ref('')
const submitting = ref(false)

async function submit() {
  errorText.value = ''
  submitting.value = true
  try {
    const profile = await signIn(username.value.trim(), password.value)
    if (!profile) {
      errorText.value = '无法确认登录状态，请重试。'
      return
    }
    await router.replace({ name: profile.role === 'STAFF' ? 'staff' : 'catalog' })
  } catch (error) {
    errorText.value = error instanceof ApiError && error.status === 401
      ? '账号或密码有误。'
      : errorMessage(error, '登录失败，请重试。')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="panel login-panel">
    <h1>登录</h1>
    <form class="form" @submit.prevent="submit">
      <label class="field">
        <span>账号</span>
        <input v-model="username" autocomplete="username" maxlength="64" required>
      </label>
      <label class="field">
        <span>密码</span>
        <input v-model="password" type="password" autocomplete="current-password" required>
      </label>
      <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
      <button class="primary" type="submit" :disabled="submitting">{{ submitting ? '登录中…' : '登录' }}</button>
    </form>
  </section>
</template>
