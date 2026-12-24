import { createRouter, createWebHistory } from 'vue-router'
import { refreshSession } from './session'
import CatalogPage from './views/CatalogPage.vue'
import LoginPage from './views/LoginPage.vue'
import StaffPage from './views/StaffPage.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'catalog', component: CatalogPage },
    { path: '/login', name: 'login', component: LoginPage },
    { path: '/staff', name: 'staff', component: StaffPage },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  if (to.name !== 'staff') return
  try {
    const profile = await refreshSession()
    if (!profile) return { name: 'login' }
    if (profile.role !== 'STAFF') return { name: 'catalog' }
  } catch {
    return { name: 'login' }
  }
})

export default router
