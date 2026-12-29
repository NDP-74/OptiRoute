import { createRouter, createWebHistory } from 'vue-router'
import { useDriverAccessStore } from '../stores/driverAccess'
import FeaturePlaceholderView from '../views/FeaturePlaceholderView.vue'
import HomeView from '../views/HomeView.vue'
import LoginView from '../views/LoginView.vue'
import RoutesView from '../views/RoutesView.vue'
import RouteDetailView from '../views/RouteDetailView.vue'
import AbsenceView from '../views/AbsenceView.vue'
import FeesView from '../views/FeesView.vue'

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
      component: HomeView,
      meta: { requiresDriver: true },
    },
    {
      path: '/itineraires',
      name: 'driver-routes',
      component: RoutesView,
      meta: { requiresDriver: true },
    },
    {
      path: '/itineraires/:id',
      name: 'driver-route-detail',
      component: RouteDetailView,
      meta: { requiresDriver: true },
    },
    {
      path: '/absence',
      name: 'driver-absence',
      component: AbsenceView,
      meta: { requiresDriver: true },
    },
    {
      path: '/entretien',
      name: 'driver-maintenance',
      component: FeaturePlaceholderView,
      props: { title: 'Entretien du matériel' },
      meta: { requiresDriver: true },
    },
    {
      path: '/frais',
      name: 'driver-fees',
      component: FeesView,
      meta: { requiresDriver: true },
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

router.beforeEach((to) => {
  if (to.meta.requiresDriver && !useDriverAccessStore().allowed) return { name: 'login' }
})

export default router
