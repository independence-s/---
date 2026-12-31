import { createRouter, createWebHistory } from 'vue-router'
import { refreshSession } from './session'
import CatalogPage from './views/CatalogPage.vue'
import LoginPage from './views/LoginPage.vue'
import StaffPage from './views/StaffPage.vue'
import OrdersPage from './views/OrdersPage.vue'
import PickupPage from './views/PickupPage.vue'
import WishesPage from './views/WishesPage.vue'
import ProfilePage from './views/ProfilePage.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'catalog', component: CatalogPage },
    { path: '/login', name: 'login', component: LoginPage },
    { path: '/profile', name: 'profile', component: ProfilePage },
    { path: '/admin', name: 'admin', component: () => import('./views/AdminPage.vue') },
    { path: '/staff', name: 'staff', component: StaffPage },
    { path: '/orders', name: 'orders', component: OrdersPage, props: { staff: false } },
    { path: '/wishes', name: 'wishes', component: WishesPage, props: { staff: false } },
    { path: '/staff/orders', name: 'staff-orders', component: OrdersPage, props: { staff: true } },
    { path: '/staff/pickup', name: 'staff-pickup', component: PickupPage },
    { path: '/staff/wishes', name: 'staff-wishes', component: WishesPage, props: { staff: true } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  const staffPage = to.name === 'staff' || to.name === 'staff-orders' || to.name === 'staff-pickup' || to.name === 'staff-wishes'
  const profilePage = to.name === 'profile'
  const adminPage = to.name === 'admin'
  if (!staffPage && !profilePage && !adminPage && to.name !== 'orders' && to.name !== 'wishes') return
  const login = { name: 'login', query: { username: to.query.username } }
  try {
    const profile = await refreshSession()
    if (!profile) return login
    const requiredRole = adminPage ? 'ADMIN' : staffPage ? 'STAFF' : 'DINER'
    if (!profilePage && profile.role !== requiredRole) return { name: 'catalog' }
  } catch {
    return login
  }
})

export default router
