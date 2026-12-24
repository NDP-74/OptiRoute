<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { apiBaseUrl } from '@/api/baseUrl'
import { useDriverAccessStore } from '@/stores/driverAccess'

interface RouteItem {
  id: string
  title: string
}

interface Day {
  date: string
  routes: RouteItem[]
}

interface DriverRoutes {
  today: Day
  tomorrow: Day
}

const driverAccess = useDriverAccessStore()
const routes = ref<DriverRoutes | null>(null)
const loading = ref(true)
const error = ref('')
const groups = computed(() => routes.value ? [
  { label: "Aujourd'hui", day: routes.value.today },
  { label: 'Demain', day: routes.value.tomorrow },
] : [])

async function loadRoutes() {
  loading.value = true
  error.value = ''
  try {
    const response = await fetch(`${apiBaseUrl}/api/mobile/routes`, {
      headers: { Authorization: `Bearer ${driverAccess.token}` },
    })
    if (response.status === 401 || response.status === 403) {
      error.value = 'Votre session ne permet plus de consulter les itinéraires. Reconnectez-vous.'
      return
    }
    if (!response.ok) {
      error.value = 'Impossible de charger les itinéraires. Réessayez.'
      return
    }
    routes.value = await response.json() as DriverRoutes
  } catch {
    error.value = 'Impossible de joindre le serveur. Vérifiez votre connexion.'
  } finally {
    loading.value = false
  }
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long' })
    .format(new Date(`${value}T12:00:00`))
}

onMounted(loadRoutes)
</script>

<template>
  <main class="page">
    <div class="content">
      <RouterLink :to="{ name: 'driver-home' }" class="back">
        <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
          stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7" /></svg>
        Accueil
      </RouterLink>

      <header class="heading">
        <p>VOTRE PLANNING</p>
        <h1>Mes itinéraires</h1>
        <span>Vos trajets d'aujourd'hui et de demain.</span>
      </header>

      <p v-if="loading" class="state" role="status">Chargement des itinéraires…</p>
      <div v-else-if="error" class="state error" role="alert">
        <p>{{ error }}</p>
        <button type="button" @click="loadRoutes">Réessayer</button>
      </div>
      <template v-else-if="routes">
        <section v-for="group in groups"
          :key="group.day.date" class="day" :aria-label="group.label">
          <div class="day-heading">
            <h2>{{ group.label }}</h2>
            <span>{{ formatDate(group.day.date) }}</span>
          </div>
          <p v-if="group.day.routes.length === 0" class="empty">Aucun itinéraire prévu.</p>
          <ul v-else class="route-list">
            <li v-for="route in group.day.routes" :key="route.id">
              <RouterLink :to="{ name: 'driver-route-detail', params: { id: route.id } }" class="route-card">
                <span class="route-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                    stroke-linecap="round" stroke-linejoin="round">
                    <circle cx="6" cy="18" r="2" /><circle cx="18" cy="6" r="2" />
                    <path d="M8 18h6a4 4 0 0 0 0-8h-4a4 4 0 0 1 0-8h1" />
                  </svg>
                </span>
                <span class="route-title">{{ route.title }}</span>
                <svg class="arrow" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                  stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 5l7 7-7 7" /></svg>
              </RouterLink>
            </li>
          </ul>
        </section>
      </template>
    </div>
  </main>
</template>

<style scoped>
.page {
  min-height: 100vh;
  min-height: 100dvh;
  padding: max(20px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right))
    max(24px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left));
  background: #f5f7fb;
}

.content { max-width: 560px; margin: 0 auto; }
.back { min-height: 44px; display: inline-flex; align-items: center; gap: 5px; color: #315a9c; font-size: 14px; font-weight: 700; text-decoration: none; }
.back svg { width: 20px; height: 20px; }
.heading { margin: 24px 0 32px; }
.heading p { margin: 0 0 8px; color: #8290a4; font-size: 10px; font-weight: 800; letter-spacing: 0.13em; }
.heading h1 { margin: 0 0 8px; color: #17243b; font-size: 28px; letter-spacing: -0.035em; }
.heading span { color: #748197; font-size: 14px; }
.day + .day { margin-top: 30px; }
.day-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.day-heading h2 { margin: 0; color: #1d2b42; font-size: 17px; }
.day-heading > span { color: #8290a4; font-size: 13px; }
.route-list { display: grid; gap: 10px; margin: 0; padding: 0; list-style: none; }
.route-card { min-height: 76px; display: flex; align-items: center; gap: 14px; padding: 14px 16px; border: 1px solid #e8edf5; border-radius: 17px; background: #fff; color: inherit; text-decoration: none; box-shadow: 0 4px 14px rgb(29 51 84 / 4%); }
.route-card:active { background: #f8faff; }
.route-icon { width: 44px; height: 44px; flex: 0 0 44px; display: grid; place-items: center; border-radius: 13px; background: #eaf2ff; color: #2a66ce; }
.route-icon svg { width: 23px; height: 23px; }
.route-title { flex: 1; min-width: 0; overflow-wrap: anywhere; color: #1d2b42; font-size: 15px; font-weight: 700; }
.arrow { width: 20px; height: 20px; flex: 0 0 20px; color: #a4afbf; }
.state, .empty { margin: 0; padding: 22px; border: 1px solid #e8edf5; border-radius: 17px; background: #fff; color: #748197; font-size: 14px; line-height: 1.5; text-align: center; }
.error { color: #9c2c2c; }
.error p { margin: 0 0 12px; }
.error button { min-height: 44px; padding: 8px 18px; border: 0; border-radius: 10px; background: #eaf2ff; color: #315a9c; font-weight: 700; cursor: pointer; }
.back:focus-visible, .route-card:focus-visible, button:focus-visible { outline: 3px solid #70a5ff; outline-offset: 3px; }
</style>
