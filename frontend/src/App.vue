<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, RouterView, useRouter } from 'vue-router'
import { Bowl } from '@element-plus/icons-vue'
import { errorMessage } from './api'
import { refreshSession, signOut, user } from './session'

const router = useRouter()
const notice = ref('')
const leaving = ref(false)
const initial = computed(() => (user.value?.username ?? '?').slice(0, 1).toUpperCase())

onMounted(() => {
  void refreshSession().catch(() => {
    notice.value = '暂时无法确认登录状态。'
  })
})

async function handleLogout() {
  leaving.value = true
  notice.value = ''
  try {
    await signOut()
    await router.replace({ name: 'catalog' })
  } catch (error) {
    notice.value = errorMessage(error, '退出失败，请重试。')
  } finally {
    leaving.value = false
  }
}
</script>

<template>
  <header class="topbar">
    <div class="topbar-content">
      <RouterLink to="/" class="brand">
        <span class="brand-mark" aria-hidden="true"><el-icon><Bowl /></el-icon></span>
        <strong class="brand-name">信大食堂</strong>
      </RouterLink>
      <nav class="navigation" aria-label="主导航">
        <RouterLink to="/" exact-active-class="nav-active">浏览菜单</RouterLink>
        <RouterLink v-if="user?.role === 'ADMIN'" to="/admin" exact-active-class="nav-active">校级管理</RouterLink>
        <RouterLink v-if="user?.role === 'STAFF'" to="/staff" exact-active-class="nav-active">
          店铺管理
        </RouterLink>
        <RouterLink v-if="user?.role === 'STAFF'" to="/staff/orders" exact-active-class="nav-active">
          商家订单
        </RouterLink>
        <RouterLink v-if="user?.role === 'STAFF'" to="/staff/pickup" exact-active-class="nav-active">
          取餐核验
        </RouterLink>
        <RouterLink v-if="user?.role === 'STAFF'" to="/staff/wishes" exact-active-class="nav-active">
          菜品心愿
        </RouterLink>
        <RouterLink v-if="user?.role === 'DINER'" to="/orders" exact-active-class="nav-active">
          我的订单
        </RouterLink>
        <RouterLink v-if="user?.role === 'DINER'" to="/wishes" exact-active-class="nav-active">
          我的心愿
        </RouterLink>
      </nav>
      <div class="header-user">
        <template v-if="user">
          <RouterLink to="/profile" class="account-link" exact-active-class="account-link--active">
            <span class="avatar" aria-hidden="true">{{ initial }}</span>
            <span class="account-label">
              <span class="account-name">{{ user.username }}</span>
              <small>个人资料</small>
            </span>
          </RouterLink>
          <button class="ghost-button" type="button" :disabled="leaving" @click="handleLogout">退出</button>
        </template>
        <RouterLink v-else class="login-link" to="/login">登录</RouterLink>
      </div>
    </div>
  </header>

  <main class="content">
    <p v-if="notice" role="alert" class="alert">{{ notice }}</p>
    <RouterView />
  </main>
</template>

<style scoped>
.account-link { display: flex; align-items: center; gap: .45rem; min-width: 0; border-radius: .45rem; }
.account-label { display: grid; line-height: 1.2; min-width: 0; }
.account-label small { color: var(--brand-strong); font-size: .8rem; font-weight: 650; white-space: nowrap; }
.account-link:hover small, .account-link--active small { text-decoration: underline; text-underline-offset: .16em; }
</style>
