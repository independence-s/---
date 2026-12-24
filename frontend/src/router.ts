import { createRouter, createWebHistory } from 'vue-router'
import { refreshSession } from './session'
import CatalogPage from './views/CatalogPage.vue'
import LoginPage from './views/LoginPage.vue'
import StaffPage from './views/StaffPage.vue'
import OrdersPage from './views/OrdersPage.vue'
import PickupPage from './views/PickupPage.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'catalog', component: CatalogPage },
    { path: '/login', name: 'login', component: LoginPage },
    { path: '/staff', name: 'staff', component: StaffPage },
    { path: '/orders', name: 'orders', component: OrdersPage, props: { staff: false } },
    { path: '/staff/orders', name: 'staff-orders', component: OrdersPage, props: { staff: true } },
    { path: '/staff/pickup', name: 'staff-pickup', component: PickupPage },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  const staffPage = to.name === 'staff' || to.name === 'staff-orders' || to.name === 'staff-pickup'
  if (!staffPage && to.name !== 'orders') return
  try {
    const profile = await refreshSession()
    if (!profile) return { name: 'login' }
    if (profile.role !== (staffPage ? 'STAFF' : 'DINER')) return { name: 'catalog' }
  } catch {
    return { name: 'login' }
  }
})

export default router
