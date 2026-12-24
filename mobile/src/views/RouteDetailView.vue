<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { apiBaseUrl } from '@/api/baseUrl'
import RouteMap from '@/components/RouteMap.vue'
import { useDriverAccessStore } from '@/stores/driverAccess'

interface RouteDetail {
  id: string
  title: string
  originAddress: string | null
  originLat: number
  originLng: number
  destinationAddress: string | null
  destinationLat: number
  destinationLng: number
  durationSeconds: number | null
  polyline: string | null
}

const route = useRoute()
const driverAccess = useDriverAccessStore()
const detail = ref<RouteDetail | null>(null)
const loading = ref(true)
const error = ref('')
const attempt = ref(0)

watch([() => route.params.id, attempt], async ([id], _previous, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  detail.value = null
  loading.value = true
  error.value = ''

  if (typeof id !== 'string' || !/^\d+$/.test(id)) {
    error.value = 'Identifiant d’itinéraire invalide.'
    loading.value = false
    return
  }

  try {
    const response = await fetch(`${apiBaseUrl}/api/mobile/routes/${id}`, {
      headers: { Authorization: `Bearer ${driverAccess.token}` },
      signal: controller.signal,
    })
    if (response.status === 401 || response.status === 403) {
      error.value = 'Votre session ne permet plus de consulter cet itinéraire. Reconnectez-vous.'
      return
    }
    if (response.status === 404) {
      error.value = 'Cet itinéraire est introuvable ou ne vous est plus attribué.'
      return
    }
    if (!response.ok) {
      error.value = 'Impossible de charger cet itinéraire. Réessayez.'
      return
    }
    const result = await response.json() as RouteDetail
    if (!controller.signal.aborted) detail.value = result
  } catch {
    if (!controller.signal.aborted) error.value = 'Impossible de joindre le serveur. Vérifiez votre connexion.'
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

function formatDuration(seconds: number | null) {
  if (seconds === null) return 'Non renseignée'
  const minutes = Math.ceil(seconds / 60)
  const hours = Math.floor(minutes / 60)
  const remaining = minutes % 60
  if (hours === 0) return `${minutes} min`
  return remaining === 0 ? `${hours} h` : `${hours} h ${String(remaining).padStart(2, '0')}`
}
</script>

<template>
  <main class="page">
    <div class="content">
      <RouterLink :to="{ name: 'driver-routes' }" class="back">
        <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
          stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7" /></svg>
        Mes itinéraires
      </RouterLink>

      <p v-if="loading" class="state" role="status">Chargement de l'itinéraire…</p>
      <div v-else-if="error" class="state error" role="alert">
        <p>{{ error }}</p>
        <button type="button" @click="attempt++">Réessayer</button>
      </div>
      <template v-else-if="detail">
        <header class="heading">
          <p>VOTRE ITINÉRAIRE</p>
          <h1>{{ detail.title }}</h1>
        </header>

        <RouteMap :polyline="detail.polyline"
          :origin="{ lat: detail.originLat, lng: detail.originLng }"
          :destination="{ lat: detail.destinationLat, lng: detail.destinationLng }" />

        <section class="details" aria-labelledby="details-title">
          <h2 id="details-title">Informations du trajet</h2>
          <div class="detail-row">
            <span class="marker marker-start" aria-hidden="true"></span>
            <div><p class="label">Départ</p><p class="value">{{ detail.originAddress || 'Adresse non renseignée' }}</p></div>
          </div>
          <div class="detail-row">
            <span class="marker marker-end" aria-hidden="true"></span>
            <div><p class="label">Arrivée</p><p class="value">{{ detail.destinationAddress || 'Adresse non renseignée' }}</p></div>
          </div>
          <div class="duration">
            <span>Durée du trajet</span>
            <strong>{{ formatDuration(detail.durationSeconds) }}</strong>
          </div>
        </section>
      </template>
    </div>
  </main>
</template>

<style scoped>
.page { min-height: 100vh; min-height: 100dvh; padding: max(20px, env(safe-area-inset-top)) max(20px, env(safe-area-inset-right)) max(24px, env(safe-area-inset-bottom)) max(20px, env(safe-area-inset-left)); background: #f5f7fb; }
.content { max-width: 560px; margin: 0 auto; }
.back { min-height: 44px; display: inline-flex; align-items: center; gap: 5px; color: #315a9c; font-size: 14px; font-weight: 700; text-decoration: none; }
.back svg { width: 20px; height: 20px; }
.heading { margin: 24px 0 20px; }
.heading > p { margin: 0 0 8px; color: #8290a4; font-size: 10px; font-weight: 800; letter-spacing: 0.13em; }
h1 { margin: 0; color: #17243b; font-size: 26px; letter-spacing: -0.035em; overflow-wrap: anywhere; }
.details { margin-top: 20px; padding: 20px; border: 1px solid #e8edf5; border-radius: 18px; background: #fff; box-shadow: 0 4px 14px rgb(29 51 84 / 4%); }
.details h2 { margin: 0 0 20px; color: #1d2b42; font-size: 16px; }
.detail-row { display: flex; align-items: flex-start; gap: 13px; margin-top: 18px; }
.marker { width: 13px; height: 13px; flex: 0 0 13px; margin-top: 3px; border-radius: 50%; }
.marker-start { border: 3px solid #2a66ce; background: #eaf2ff; }
.marker-end { border: 3px solid #c17a22; background: #fff2df; }
.label { margin: 0 0 4px; color: #8290a4; font-size: 12px; font-weight: 600; }
.value { margin: 0; color: #1d2b42; font-size: 14px; line-height: 1.5; overflow-wrap: anywhere; }
.duration { display: flex; justify-content: space-between; gap: 12px; margin-top: 22px; padding-top: 18px; border-top: 1px solid #edf1f6; color: #748197; font-size: 14px; }
.duration strong { color: #1d2b42; text-align: right; }
.state { margin: 28px 0 0; padding: 22px; border: 1px solid #e8edf5; border-radius: 17px; background: #fff; color: #748197; font-size: 14px; line-height: 1.5; text-align: center; }
.error { color: #9c2c2c; }
.error p { margin: 0 0 12px; }
.error button { min-height: 44px; padding: 8px 18px; border: 0; border-radius: 10px; background: #eaf2ff; color: #315a9c; font-weight: 700; cursor: pointer; }
.back:focus-visible, button:focus-visible { outline: 3px solid #70a5ff; outline-offset: 3px; }
</style>
