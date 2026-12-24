import { createRouter, createWebHistory } from 'vue-router'
import { useDriverAccessStore } from '../stores/driverAccess'
import FeaturePlaceholderView from '../views/FeaturePlaceholderView.vue'
import HomeView from '../views/HomeView.vue'
import LoginView from '../views/LoginView.vue'
import RoutesView from '../views/RoutesView.vue'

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
      component: FeaturePlaceholderView,
      props: { title: "Détail de l'itinéraire", backName: 'driver-routes', backLabel: 'Mes itinéraires' },
      meta: { requiresDriver: true },
    },
    {
      path: '/absence',
      name: 'driver-absence',
      component: FeaturePlaceholderView,
      props: { title: "Demande d'absence" },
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
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

router.beforeEach((to) => {
  if (to.meta.requiresDriver && !useDriverAccessStore().allowed) return { name: 'login' }
})

export default router
