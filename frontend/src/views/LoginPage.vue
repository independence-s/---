<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, errorMessage } from '../api'
import { signIn } from '../session'

const router = useRouter()
const route = useRoute()
const suggestedUsername = route.query.username
const username = ref(typeof suggestedUsername === 'string' ? suggestedUsername.slice(0, 64) : '')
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
    await router.replace({ name: profile.role === 'ADMIN' ? 'admin' : profile.role === 'STAFF' ? 'staff' : 'catalog' })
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
  <div class="login-stage">
    <section class="login-art">
      <p class="eyebrow eyebrow--light">CAMPUS CANTEEN · 信大食堂</p>
      <h1>好好吃饭，<br>是今天的<span class="accent">头等大事</span>。</h1>
      <p class="login-art__text">选好食堂和楼层，找到喜欢的店。下单后查看取餐号，等商家叫号。</p>
      <div class="login-art__chips">
        <span>🍚 今日菜单</span>
        <span>⏱ 错峰自取</span>
        <span>🎫 取餐号</span>
      </div>
    </section>

    <section class="panel login-panel">
      <p class="eyebrow">WELCOME BACK</p>
      <h2>登录账号</h2>
      <p class="subheading">师生账号可下单，商家账号可处理订单。</p>
      <form class="form" @submit.prevent="submit">
        <label class="field">
          <span>账号</span>
          <el-input
            v-model="username"
            size="large"
            autocomplete="username"
            maxlength="64"
            placeholder="请输入账号"
          />
        </label>
        <label class="field">
          <span>密码</span>
          <el-input
            v-model="password"
            type="password"
            size="large"
            autocomplete="current-password"
            placeholder="请输入密码"
          />
        </label>
        <p v-if="errorText" class="alert" role="alert">{{ errorText }}</p>
        <el-button class="block" type="primary" size="large" round native-type="submit" :loading="submitting">
          {{ submitting ? '登录中…' : '登录' }}
        </el-button>
      </form>
      <p class="login-hint">师生用 demo-diner 登录。商家用 demo-staff 或 demo-staff-2 至 demo-staff-12 登录。</p>
    </section>
  </div>
</template>
