<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, reactive, watch } from 'vue'
import { ArrowUpDown, Clock, LockKeyhole, Pencil, Plus, X } from 'lucide-vue-next'
import HereAutocompleteInput from './HereAutocompleteInput.vue'

import { calculateRoute } from '@/api/here/mapsApi'
import { getApiErrorMessage } from '@/api/utils'
import { formatParisDateTimeLocal, parisDateTimeLocalToIso } from '@/utils/formatters'
import { useNotification } from '@/composables/useNotification'

import type { Position } from '@/models/route/Position'
import type { RouteRequest, RouteResponse, RouteWaypoint } from '@/models/route/Route'
import type { EventResponse } from '@/models/Event'

interface RoutePlace {
    name: string
    address: string
    position: { lat: number; lng: number } | null
    eventId?: number
    eventLabel?: string
}

const props = defineProps<{
    initialRequest?: RouteRequest | null
    removableEvents?: boolean
    disableCalculation?: boolean
    onlyMode?: RouteRequest['mode']
    editMode?: boolean
    recalculationRequired?: boolean
    autoCalculateEvents?: boolean
    eventCalculationMode?: RouteRequest['mode']
    events?: EventResponse[]
}>()

const tractorId = defineModel<number | null>('tractorId', { default: null })
const semiTrailerId = defineModel<number | null>('semiTrailerId', { default: null })
const driverId = defineModel<number | null>('driverId', { default: null })
const emptyTrip = defineModel<boolean>('emptyTrip', { default: false })

//Variables
const departureMode = ref('NOW')
const isSubmitting = ref(false)
const MAX_WAYPOINTS = 10
const notification = useNotification()

const emit = defineEmits<{
    'route-calculated': [data: { response: RouteResponse; request: RouteRequest }]
    changed: [draft: RouteRequest | null, pendingEndpoint: boolean, timeChanged: boolean]
    'remove-event': [eventId: number]
    'edit-event': [eventId: number]
}>()

const form = reactive({
    origin: null as RoutePlace | null,
    destination: null as RoutePlace | null,
    waypoints: [] as (RoutePlace | null)[],

    routeTime: null as string | null,

    mode: 'FASTEST' as RouteRequest['mode'],
})

function toPlace(position: RouteWaypoint): RoutePlace {
    return {
        name: position.name ?? '',
        address: position.address ?? '',
        eventId: position.eventId,
        position: {
            lat: position.lat,
            lng: position.lng,
        },
    }
}

// Convertit un ISO string (UTC ou avec offset) en heure de Paris attendue par <input type="datetime-local">,
// quel que soit le fuseau du navigateur
function toDateTimeLocalValue(isoValue: string): string | null {
    const date = new Date(isoValue)
    if (Number.isNaN(date.getTime())) return null

    return formatParisDateTimeLocal(isoValue)
}

function applyInitialRequest(request: RouteRequest | null | undefined) {
    if (!request) return

    form.origin = toPlace(request.origin)
    form.destination = toPlace(request.destination)
    form.waypoints = (request.waypoints ?? []).map(toPlace)
    form.routeTime = request.routeTime ? toDateTimeLocalValue(request.routeTime) : null
    form.mode = request.mode
    departureMode.value = request.timeMode === 'ARRIVAL' ? 'ARRIVALTIME' : 'PLANNED'
}

let formRevision = 0
let suppressChanges = false
let calculatedTimeSelection: string | null = null
let eventRecalculationPending = false
let unmounted = false
onBeforeUnmount(() => {
    unmounted = true
    eventRecalculationPending = false
    formRevision++
})
const pendingEndpoints = reactive({ origin: false, destination: false })
function timeSelection() {
    return departureMode.value === 'NOW' ? 'NOW' : `${departureMode.value}:${form.routeTime ?? ''}`
}
function markChanged() {
    if (suppressChanges) return
    formRevision++
    emit('changed', draftRequest(), pendingEndpoints.origin || pendingEndpoints.destination,
        calculatedTimeSelection !== timeSelection())
}
watch(form, markChanged, { flush: 'sync' })
watch(departureMode, markChanged, { flush: 'sync' })
watch(emptyTrip, () => { formRevision++ }, { flush: 'sync' })
function syncEvents(events: EventResponse[] | undefined, recalculate = true) {
    if (!events) return
    const routingPoints = () => JSON.stringify(form.waypoints
        .filter(place => place?.eventId != null && place.position != null)
        .map(place => [place!.eventId, place!.position!.lat, place!.position!.lng]))
    const previous = routingPoints()
    suppressChanges = true
    const eventById = new Map(events.map(event => [event.id, event]))
    const represented = new Set<number>()
    form.waypoints = form.waypoints.flatMap(place => {
        if (place?.eventId == null) return [place]
        const event = eventById.get(place.eventId)
        if (!event) return []
        represented.add(event.id)
        return [eventPlace(event)]
    })
    for (const event of events) {
        if (!represented.has(event.id)) form.waypoints.push(eventPlace(event))
    }
    suppressChanges = false
    if (routingPoints() !== previous) {
        markChanged()
        if (recalculate && props.autoCalculateEvents) {
            eventRecalculationPending = true
            void calculateForEvents()
        }
    }
}
watch(() => props.initialRequest, request => {
    applyInitialRequest(request)
    syncEvents(props.events, false)
    calculatedTimeSelection = request ? timeSelection() : null
}, { immediate: true })
watch(() => props.events, (events, previous) => syncEvents(events, previous !== undefined),
    { immediate: true, deep: true })

// Functions

function eventPlace(event: EventResponse): RoutePlace {
    return {
        name: event.pointOfInterestLabel ?? event.costParameterLabel,
        address: event.pointOfInterestLabel ?? '',
        eventId: event.id,
        eventLabel: event.costParameterLabel,
        position: event.pointOfInterestLatitude != null && event.pointOfInterestLongitude != null
            ? { lat: event.pointOfInterestLatitude, lng: event.pointOfInterestLongitude } : null,
    }
}

function toPosition(place: RoutePlace & { position: { lat: number; lng: number } }): Position {
    return {
        name: place.name,
        address: place.address,
        lat: place.position.lat,
        lng: place.position.lng
    }
}

function swapWithPrevious(index: number) {
    if (index <= 0 || isEventRow(index) || isEventRow(index - 1)) return

    const current = getRowValue(index)
    const previous = getRowValue(index - 1)

    setRowValue(index, previous)
    setRowValue(index - 1, current)
}

const rowCount = computed(() => form.waypoints.length + 2)
const lastRowIndex = computed(() => rowCount.value - 1)

function getRowValue(index: number) {
    if (index === 0) return form.origin
    if (index === lastRowIndex.value) return form.destination

    return form.waypoints[index - 1]
}

function isEventRow(index: number) {
    return getRowValue(index)?.eventId != null
}

function updateRowValue(index: number, value: RoutePlace | null) {
    if (isEventRow(index)) return
    if (index === 0) pendingEndpoints.origin = false
    if (index === lastRowIndex.value) pendingEndpoints.destination = false
    setRowValue(index, value)
}

function markLocationInput(index: number) {
    if (index === 0) pendingEndpoints.origin = true
    if (index === lastRowIndex.value) pendingEndpoints.destination = true
    markChanged()
}

function setRowValue(index: number, value: RoutePlace | null | undefined) {
    if (index === 0) {
        form.origin = value ?? null
        return
    }

    if (index === lastRowIndex.value) {
        form.destination = value ?? null
        return
    }

    form.waypoints[index - 1] = value ?? null
}

function rowLabel(index: number) {
    if (index === 0) return 'Départ'
    if (index === lastRowIndex.value) return 'Arrivée'

    return `Étape ${index}`
}

function removeWaypointAt(index: number) {
    if (index <= 0 || index >= lastRowIndex.value) return
    const eventId = getRowValue(index)?.eventId
    if (eventId != null) {
        if (props.removableEvents) emit('remove-event', eventId)
        return
    }
    if (form.waypoints[index - 1] == null) {
        suppressChanges = true
        form.waypoints.splice(index - 1, 1)
        suppressChanges = false
    } else {
        form.waypoints.splice(index - 1, 1)
    }
}

function addWaypoint() {
    if (form.waypoints.filter(place => place?.position || place == null).length >= MAX_WAYPOINTS) {
        return
    }

    suppressChanges = true
    form.waypoints.push(null)
    suppressChanges = false
}

function draftRequest(): RouteRequest | null {
    if (!form.origin?.position || !form.destination?.position) return null
    const effectiveRouteTime = toOffsetDateTime(form.routeTime) ?? new Date().toISOString()
    const waypoints = form.waypoints
        .filter((place): place is RoutePlace & { position: { lat: number; lng: number } } => place?.position != null)
        .map(place => ({ ...toPosition(place), eventId: place.eventId }))
    return {
        origin: toPosition({ ...form.origin, position: form.origin.position }),
        destination: toPosition({ ...form.destination, position: form.destination.position }),
        waypoints,
        routeTime: effectiveRouteTime,
        timeMode: departureMode.value === 'ARRIVALTIME' ? 'ARRIVAL' : 'DEPARTURE',
        mode: form.mode,
        tractorId: tractorId.value ?? undefined,
        semiTrailerId: semiTrailerId.value ?? undefined,
        driverId: driverId.value ?? undefined,
        emptyTrip: emptyTrip.value,
    }
}

async function calculateForEvents() {
    await nextTick()
    if (unmounted || !eventRecalculationPending || isSubmitting.value) return
    eventRecalculationPending = false
    await submit(props.eventCalculationMode ?? props.onlyMode)
}

async function submit(onlyMode = props.onlyMode) {
    const draft = draftRequest()
    if (!draft || isSubmitting.value || props.disableCalculation || pendingEndpoints.origin || pendingEndpoints.destination) return
    if (form.waypoints.filter(place => place?.position).length > MAX_WAYPOINTS) {
        notification.error('Calcul impossible', `Limite de ${MAX_WAYPOINTS} étapes atteinte.`)
        return
    }

    isSubmitting.value = true
    const revision = formRevision

    try {
        const payload: RouteRequest = {
            ...draft,
            mode: onlyMode ?? draft.mode,
            waypoints: draft.waypoints?.map(({ name, address, lat, lng }) => ({ name, address, lat, lng })),
        }

        const response = await calculateRoute(payload, onlyMode)
        if (revision !== formRevision) return
        if (!response.routes.length) throw new Error('Aucun itinéraire disponible.')
        if (onlyMode && !response.routes.some(route => route.type === onlyMode)) {
            throw new Error('La variante demandée est indisponible.')
        }
        if (!props.editMode && (['FASTEST', 'CHEAPEST'] as const)
            .some(mode => !response.routes.some(route => route.type === mode))) {
            throw new Error('Les deux variantes d’itinéraire ne sont pas disponibles.')
        }
        calculatedTimeSelection = timeSelection()
        emit('route-calculated',
            {
                response,
                request: draft
            }
        )
    } catch (e) {
        notification.error('Calcul impossible', e instanceof Error && !('response' in e)
            ? e.message : getApiErrorMessage(e, 'L’itinéraire n’a pas pu être calculé.'))
    } finally {
        isSubmitting.value = false
        if (eventRecalculationPending) void calculateForEvents()
    }
}

function toOffsetDateTime(value: string | null) {
    if (departureMode.value === 'NOW' || !value) return null

    // La saisie est une heure de Paris (fuseau métier), pas une heure du navigateur
    return parisDateTimeLocalToIso(value)
}

</script>

<template>
    <div class="space-y-5">

        <!-- LOCATIONS -->
        <div class="relative grid gap-2" :style="{ gridTemplateRows: `repeat(${rowCount}, auto)` }">
            <div v-for="index in rowCount" :key="index - 1" class="flex items-center gap-2" :style="{ gridRow: index }">
                <div class="min-w-0 flex-1"
                    :class="isEventRow(index - 1) ? 'rounded-xl border-l-4 border-violet-300 bg-violet-50 p-1' : ''">
                    <span v-if="isEventRow(index - 1)" class="px-2 text-xs font-medium text-violet-700">
                        Événement : {{ getRowValue(index - 1)?.eventLabel ?? getRowValue(index - 1)?.name }}
                    </span>
                    <HereAutocompleteInput :model-value="getRowValue(index - 1)" :disabled="isEventRow(index - 1)"
                        @update:model-value="updateRowValue(index - 1, $event)" @input="markLocationInput(index - 1)"
                        :label="rowLabel(index - 1)" />
                </div>

                <div class="flex shrink-0 items-center justify-center gap-1">
                    <button v-if="isEventRow(index - 1) && removableEvents" type="button"
                        class="flex h-9 w-9 items-center justify-center rounded-full border border-blue-200 text-blue-600 hover:bg-blue-50"
                        aria-label="Modifier cet événement" title="Modifier cet événement"
                        @click="emit('edit-event', getRowValue(index - 1)!.eventId!)">
                        <Pencil :size="16" />
                    </button>
                    <button v-if="index - 1 === 0" type="button" @click="addWaypoint"
                        :disabled="form.waypoints.filter(place => place?.position || place == null).length >= MAX_WAYPOINTS"
                        :title="form.waypoints.filter(place => place?.position || place == null).length >= MAX_WAYPOINTS ? `Limite de ${MAX_WAYPOINTS} étapes atteinte` : 'Ajouter une étape'"
                        class="flex h-9 w-9 items-center justify-center rounded-full border border-slate-300 bg-white text-slate-600 shadow-sm transition hover:border-slate-400 hover:bg-slate-50 hover:text-slate-900 disabled:cursor-not-allowed disabled:border-slate-200 disabled:bg-slate-100 disabled:text-slate-300 disabled:shadow-none"
                        aria-label="Ajouter une étape">
                        <Plus :size="16" :stroke-width="2" aria-hidden="true" />
                    </button>

                    <LockKeyhole v-else-if="isEventRow(index - 1) && !removableEvents" :size="16" class="text-slate-400"
                        aria-label="Étape liée à un événement, non supprimable" />

                    <button v-else-if="index - 1 !== lastRowIndex" type="button" @click="removeWaypointAt(index - 1)"
                        class="flex h-9 w-9 items-center justify-center rounded-full border border-red-200 bg-red-50 text-red-600 shadow-sm transition hover:bg-red-100"
                        :aria-label="isEventRow(index - 1) ? 'Supprimer cet événement' : 'Supprimer cette étape'"
                        :title="isEventRow(index - 1) ? 'Supprimer cet événement' : 'Supprimer cette étape'">
                        <X :size="16" :stroke-width="2" aria-hidden="true" />
                    </button>
                </div>
            </div>

            <template v-for="index in rowCount - 1" :key="`swap-${index}`">
                <button v-if="!isEventRow(index) && !isEventRow(index - 1)" type="button"
                    @click="swapWithPrevious(index)" :style="{ gridRow: `${index} / span 2`, top: '50%' }"
                    class="absolute right-11 z-10 flex h-8 w-8 -translate-y-1/2 items-center justify-center rounded-full border border-slate-300 bg-white text-slate-600 shadow-sm transition hover:border-slate-400 hover:bg-slate-50 hover:text-slate-900"
                    aria-label="Inverser avec le champ précédent" title="Inverser avec le champ précédent">
                    <ArrowUpDown :size="16" :stroke-width="2" aria-hidden="true" />
                </button>
            </template>
        </div>

        <!-- DEPARTURE TIME -->
        <div class="space-y-1.5">

            <label class="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <Clock :size="14" />
                Heure
            </label>

            <select v-model="departureMode"
                class="w-full rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-sm shadow-sm transition focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/20">
                <option value="NOW">
                    Départ maintenant
                </option>

                <option value="PLANNED">
                    Départ prévu à
                </option>

                <option value="ARRIVALTIME">
                    Arrivée à
                </option>
            </select>

            <input v-if="departureMode === 'PLANNED' || departureMode === 'ARRIVALTIME'" v-model="form.routeTime"
                type="datetime-local"
                class="w-full rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-sm shadow-sm transition focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/20" />

        </div>

        <!-- BUTTON -->
        <button v-if="!disableCalculation" @click="submit()"
            :disabled="isSubmitting || pendingEndpoints.origin || pendingEndpoints.destination"
            class="w-full rounded-xl p-3 text-white transition disabled:cursor-not-allowed disabled:opacity-80"
            :class="isSubmitting ? 'bg-slate-700' : 'bg-slate-900 hover:bg-slate-800'">
            <span class="flex items-center justify-center gap-2">
                <svg v-if="isSubmitting" class="h-4 w-4 animate-spin" viewBox="0 0 24 24" fill="none"
                    xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
                    <circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4" />
                    <path class="opacity-75"
                        d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A8 8 0 0112 4v4a4 4 0 00-2.236 6.97l-3.764 2.321z"
                        fill="currentColor" />
                </svg>

                <span>
                    {{ isSubmitting ? 'Calcul en cours...' : editMode && !recalculationRequired
                        ? `Rechercher l’itinéraire le plus ${onlyMode === 'CHEAPEST' ? 'économique' : 'rapide'}`
                        : "Calculer les itinéraires" }}
                </span>
            </span>
        </button>

    </div>
</template>