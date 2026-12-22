import { createRouter, createWebHistory } from 'vue-router'
import { useDriverAccessStore } from '../stores/driverAccess'
import DriverHomeView from '../views/DriverHomeView.vue'
import LoginView from '../views/LoginView.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      name: 'login',
      component: LoginView,
    },
    {
      path: '/accueil',
      name: 'driver-home',
      component: DriverHomeView,
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

router.beforeEach((to) => {
  if (to.name === 'driver-home' && !useDriverAccessStore().allowed) return { name: 'login' }
})

export default router
