<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { loadHereMaps, type HereApi } from '@/api/hereMaps'

const props = defineProps<{
  polyline: string | null
  origin: { lat: number; lng: number }
  destination: { lat: number; lng: number }
}>()

const container = ref<HTMLElement | null>(null)
const error = ref('')
let map: InstanceType<HereApi['Map']> | undefined
let resizeObserver: ResizeObserver | undefined
let disposed = false

function decodeLine(here: HereApi, value: string) {
  let parsed: unknown
  try {
    parsed = JSON.parse(value)
  } catch {
    return here.geo.LineString.fromFlexiblePolyline(value)
  }

  if (typeof parsed !== 'object' || parsed === null) throw new Error('Géométrie invalide.')
  const feature = parsed as { type?: unknown; geometry?: unknown; coordinates?: unknown }
  const geometry = feature.type === 'Feature' ? feature.geometry : feature
  if (typeof geometry !== 'object' || geometry === null) throw new Error('Géométrie invalide.')
  const line = geometry as { type?: unknown; coordinates?: unknown }
  if (line.type !== 'LineString' || !Array.isArray(line.coordinates)) throw new Error('Géométrie invalide.')

  const result = new here.geo.LineString()
  for (const coordinate of line.coordinates) {
    if (!Array.isArray(coordinate) || typeof coordinate[0] !== 'number' || typeof coordinate[1] !== 'number') {
      throw new Error('Coordonnée invalide.')
    }
    const altitude = typeof coordinate[2] === 'number' ? coordinate[2] : 0
    result.pushLatLngAlt(coordinate[1], coordinate[0], altitude)
  }
  if (result.getPointCount() < 2) throw new Error('Géométrie insuffisante.')
  return result
}

function decodeLines(here: HereApi, value: string) {
  let parsed: unknown
  try {
    parsed = JSON.parse(value)
  } catch {
    return [decodeLine(here, value)]
  }
  if (!Array.isArray(parsed)) return [decodeLine(here, value)]
  if (parsed.length === 0 || !parsed.every((line): line is string => typeof line === 'string' && line.length > 0)) {
    throw new Error('Liste de géométries invalide.')
  }
  return parsed.map(line => decodeLine(here, line))
}

function hasPosition(position: { lat: number; lng: number }) {
  return Number.isFinite(position.lat) && Number.isFinite(position.lng)
    && Math.abs(position.lat) <= 90 && Math.abs(position.lng) <= 180
    && (position.lat !== 0 || position.lng !== 0)
}

async function initializeMap() {
  if (!props.polyline) {
    error.value = 'Le tracé de cet itinéraire est indisponible.'
    return
  }
  const apiKey = import.meta.env.VITE_HERE_API_KEY
  if (!apiKey) {
    error.value = 'La carte HERE n’est pas configurée.'
    return
  }

  try {
    const here = await loadHereMaps()
    if (disposed || !container.value) return

    const lines = decodeLines(here, props.polyline)
    const layers = new here.service.Platform({ apikey: apiKey }).createDefaultLayers()
    map = new here.Map(container.value, layers.vector.normal.map, {
      center: { lat: 46.6, lng: 2.5 },
      zoom: 6,
      pixelRatio: window.devicePixelRatio || 1,
    })
    map.addEventListener('error', () => {
      error.value = 'Impossible de charger la carte HERE. Vérifiez votre connexion et la configuration.'
    })
    new here.mapevents.Behavior(new here.mapevents.MapEvents(map))
    here.ui.UI.createDefault(map, layers)

    const route = new here.map.Group()
    for (const line of lines) {
      route.addObject(new here.map.Polyline(line, {
        style: { strokeColor: '#2563eb', lineWidth: 5, lineCap: 'round', lineJoin: 'round' },
      }))
    }
    map.addObject(route)
    if (hasPosition(props.origin)) map.addObject(new here.map.Marker(props.origin))
    if (hasPosition(props.destination)) map.addObject(new here.map.Marker(props.destination))

    const bounds = route.getBoundingBox()
    if (!bounds) throw new Error('Limites du tracé indisponibles.')
    map.getViewModel().setLookAtData({
      bounds,
      padding: { top: 35, right: 35, bottom: 35, left: 35 },
    })
    resizeObserver = new ResizeObserver(() => map?.getViewPort().resize())
    resizeObserver.observe(container.value)
    map.getViewPort().resize()
  } catch (cause) {
    console.error('Erreur lors de l’affichage du trajet sur la carte HERE.', cause)
    map?.dispose()
    map = undefined
    error.value = 'Impossible d’afficher le tracé sur la carte. Vérifiez votre connexion et la configuration HERE.'
  }
}

onMounted(initializeMap)
onBeforeUnmount(() => {
  disposed = true
  resizeObserver?.disconnect()
  map?.dispose()
})
</script>

<template>
  <div class="map-wrapper">
    <div ref="container" class="map" aria-label="Carte de l'itinéraire" role="region"></div>
    <p v-if="error" class="map-error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.map-wrapper { position: relative; overflow: hidden; min-height: 280px; border-radius: 18px; background: #e7edf5; }
.map { width: 100%; height: clamp(280px, 42vh, 420px); }
.map-error { position: absolute; inset: 0; display: grid; place-items: center; margin: 0; padding: 24px; background: #edf2f8; color: #53647b; font-size: 14px; line-height: 1.5; text-align: center; }
</style>
