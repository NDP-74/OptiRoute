<script setup lang="ts">
import { computed, ref, watch } from "vue";

import { Trash2, Edit3, MapPin, Coins, Zap, ChevronLeft, ChevronRight, AlertTriangle } from "lucide-vue-next";
import AssignEventModal from "@/components/transports/AssignEventModal.vue";
import TransportEditModal from "@/components/planning/TransportEditModal.vue";
import { segmentWarnings } from "@/utils/segmentConsistency";
import { getTransportById } from "@/api/planningApi";
import { deleteEvent, getEventsByService } from "@/api/eventApi";
import { getApiErrorMessage } from "@/api/utils";
import { useNotification } from "@/composables/useNotification";
import type { EventResponse } from "@/models/Event";

import type { TransportDetail } from "@/models/transport/TransportDetail";

import TransportCostRow from "@/components/transports/TransportCostRow.vue";
import TransportDetailBlock from "@/components/transports/TransportDetailBlock.vue";
import TransportDetailItem from "@/components/transports/TransportDetailItem.vue";
import TransportMetricCard from "@/components/transports/TransportMetricCard.vue";
import TransportRouteMap from '@/components/transports/TransportRouteMap.vue'
import DeleteTransportModal from "@/components/transports/DeleteTransportModal.vue";
import AppDetailDrawer from "@/components/ui/AppDetailDrawer.vue"
import ConfirmDeleteModal from "@/components/ui/ConfirmDeleteModal.vue"

import { formatDurationSeconds, formatCurrency, formatDateTime, formatDistance } from "@/utils/formatters"
import { formatVehicleRegistration } from "@/utils/vehicleUtils"

const showDeleteModal = ref(false)
const showEventModal = ref(false)
const eventToEdit = ref<EventResponse | null>(null)
const eventToDelete = ref<EventResponse | null>(null)
const deletingEvent = ref(false)
const loadingEvents = ref(false)
const selectedRouteId = ref<number | null>(null)
const notification = useNotification()

const askDeleteTransport = () => {
    if (!transport.value) {
        return
    }

    showDeleteModal.value = true
}

const closeDeleteModal = () => {
    showDeleteModal.value = false
}

const handleTransportDeleted = () => {
    showDeleteModal.value = false
    showEditModal.value = false

    emit('deleted')
    emit('close')
}

const handleEventsChanged = async () => {
    await loadTransport();
    emit('updated');
}

const openEditEventModal = (event: EventResponse) => {
    eventToEdit.value = event
    showEventModal.value = true
}

const closeEventModal = () => {
    showEventModal.value = false
    eventToEdit.value = null
}

const closeDeleteEventModal = () => {
    if (!deletingEvent.value) {
        eventToDelete.value = null
    }
}

const confirmDeleteEvent = async () => {
    if (!eventToDelete.value || deletingEvent.value) return

    deletingEvent.value = true

    try {
        await deleteEvent(eventToDelete.value.id)
        eventToDelete.value = null
        notification.success('Événement supprimé', 'L’événement a bien été supprimé.')
        await handleEventsChanged()
    } catch (exception) {
        notification.error(
            'Suppression impossible',
            getApiErrorMessage(exception, 'L’événement n’a pas pu être supprimé.')
        )
    } finally {
        deletingEvent.value = false
    }
}

async function selectRoute(index: number): Promise<void> {
    const route = transport.value?.routes[index];
    if (!route || route.routeId === selectedRouteId.value || props.transportId === null) return;

    selectedRouteId.value = route.routeId;
    eventToDelete.value = null;
    await loadTransport();
}

const showEditModal = ref(false)
const consistencyWarnings = computed(() =>
    (transport.value?.routes.length ?? 0) > 1 ? segmentWarnings(transport.value!.routes).map(warning => warning.message) : [])

const handleEditSaved = async () => {
    await handleEventsChanged()
}

const props = defineProps<{
    open: boolean;
    transportId: number | null;
    routeId: number | null;
}>();

const emit = defineEmits<{
    close: [];
    deleted: [];
    updated: [];
}>();

const transport = ref<TransportDetail | null>(null);
const events = ref<EventResponse[]>([]);
const loading = ref(false);
const error = ref<string | null>(null);
const eventsForRoute = (routeId: number) => events.value.filter((event) => event.routeId === routeId);
const activeRouteIndex = computed(() => {
    const routes = transport.value?.routes ?? [];
    const index = routes.findIndex((route) => route.routeId === selectedRouteId.value);
    return index >= 0 ? index : 0;
});
const activeRoute = computed(() => transport.value?.routes[activeRouteIndex.value] ?? null);
const activeTransport = computed<TransportDetail | null>(() => {
    if (!transport.value || !activeRoute.value) return transport.value;

    return {
        ...transport.value,
        ...activeRoute.value,
        id: transport.value.id,
        name: transport.value.name,
        status: transport.value.status,
        driverId: transport.value.driverId,
        driverName: transport.value.driverName,
        driverEmail: transport.value.driverEmail,
        tractorId: transport.value.tractorId,
        tractorRegistration: transport.value.tractorRegistration,
        semiTrailerId: transport.value.semiTrailerId,
        semiTrailerRegistration: transport.value.semiTrailerRegistration,
        customerId: transport.value.customerId,
        customerName: transport.value.customerName,
        customerAddress: transport.value.customerAddress,
        serviceTiming: transport.value.serviceTiming,
        revenue: activeRoute.value.revenue ?? 0,
    };
});

const customerAddress = computed<string | null>(() => transport.value?.customerAddress ?? null);

const statusLabel = computed<string>(() => {
    if (!transport.value) {
        return "";
    }

    const labels: Record<string, string> = {
        PLANNED: "Planifiée",
        IN_PROGRESS: "En cours",
        COMPLETED: "Terminée",
        CANCELLED: "Annulée",
    };

    return labels[transport.value.status] ?? transport.value.status;
});

const statusClasses = computed<string>(() => {
    if (!transport.value) {
        return "bg-slate-100 text-slate-700";
    }

    const classes: Record<string, string> = {
        PLANNED: "bg-blue-100 text-blue-700",
        IN_PROGRESS: "bg-amber-100 text-amber-700",
        COMPLETED: "bg-emerald-100 text-emerald-700",
        CANCELLED: "bg-red-100 text-red-700",
    };

    return (
        classes[transport.value.status]
        ?? "bg-slate-100 text-slate-700"
    );
});

const routeModeLabel = computed<string | null>(() => {
    switch (activeRoute.value?.routeType) {
        case "FASTEST": return "Itinéraire le plus rapide";
        case "CHEAPEST": return "Itinéraire le plus économique";
        default: return null;
    }
});

const routeModeIcon = computed(() => activeRoute.value?.routeType === "CHEAPEST" ? Coins : Zap);

const tripLabel = computed<string>(() => {
    if (!transport.value) {
        return "";
    }

    return activeTransport.value?.emptyTrip ? "Trajet à vide" : "Trajet en charge";
});

const tripClasses = computed<string>(() => {
    if (!transport.value) {
        return "border-slate-200 bg-slate-100 text-slate-700";
    }

    return activeTransport.value?.emptyTrip
        ? "border-red-200 bg-red-100 text-red-700"
        : "border-emerald-200 bg-emerald-100 text-emerald-700";
});

// Jetons de requête : seule la réponse de la dernière demande est appliquée (clics rapides entre transports ou trajets)
let transportRequestToken = 0;
let eventsRequestToken = 0;

async function loadEvents(id: number, routeId: number | null): Promise<void> {
    const token = ++eventsRequestToken;
    loadingEvents.value = true;
    try {
        const loadedEvents = await getEventsByService(id, routeId ?? undefined);
        if (token === eventsRequestToken) events.value = loadedEvents;
    } catch (exception) {
        console.error(exception);
        if (token === eventsRequestToken) events.value = [];
    } finally {
        if (token === eventsRequestToken) loadingEvents.value = false;
    }
}

async function loadTransport(): Promise<void> {
    const token = ++transportRequestToken;
    if (props.transportId === null) {
        transport.value = null;
        selectedRouteId.value = null;
        events.value = [];
        return;
    }

    loading.value = true;
    error.value = null;

    try {
        const transportId = props.transportId;
        const requestedRouteId = selectedRouteId.value ?? props.routeId;
        const loadedTransport = await getTransportById(transportId, requestedRouteId ?? undefined);
        if (token !== transportRequestToken) return;
        transport.value = loadedTransport;
        selectedRouteId.value = transport.value.routes.some((route) => route.routeId === requestedRouteId)
            ? requestedRouteId
            : transport.value.routeId;
        await loadEvents(transportId, selectedRouteId.value);
    } catch (exception) {
        console.error(exception);
        if (token !== transportRequestToken) return;

        transport.value = null;
        error.value = "Une erreur est survenue pendant le chargement.";
    } finally {
        if (token === transportRequestToken) loading.value = false;
    }
}

watch(
    () => [props.open, props.transportId, props.routeId] as const,
    ([open, , routeId]) => {
        eventToDelete.value = null;
        if (open) {
            selectedRouteId.value = routeId;
            void loadTransport();
        } else {
            // Invalide les requêtes en cours : leur réponse ne doit pas réapparaître après la fermeture
            transportRequestToken++;
            eventsRequestToken++;
            loading.value = false;
            loadingEvents.value = false;
            transport.value = null;
            selectedRouteId.value = null;
            error.value = null;
        }
    },
    {
        immediate: true,
    }
);
</script>

<template>
    <AppDetailDrawer :open="open" :title="transport?.name ?? 'Détail du transport'" @close="emit('close')">

        <template #header>
            <div class="flex min-w-0 items-center justify-between gap-3">
                <div class="min-w-0">
                    <p class="text-xs font-medium uppercase tracking-wide text-blue-600">
                        Détails de l'itinéraire
                    </p>

                    <h2 class="mt-1 truncate text-lg font-semibold text-slate-900">
                        {{ transport?.name ?? "Chargement..." }}
                    </h2>

                    <div v-if="activeRoute" class="mt-0.5 flex min-w-0 items-center gap-2">
                        <p class="truncate text-sm text-slate-500">
                            {{ activeRoute.originName }} → {{ activeRoute.destinationName }}
                        </p>
                        <span class="shrink-0 text-xs text-slate-400">#{{ activeRoute.routeId }}</span>
                    </div>
                </div>

                <div v-if="transport && transport.routes.length > 1" class="flex shrink-0 items-center gap-1">
                    <button type="button"
                        class="inline-flex items-center gap-1 rounded-lg border border-slate-300 px-2 py-1.5 text-xs font-medium text-slate-700 transition hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
                        aria-label="Itinéraire précédent" :disabled="activeRouteIndex === 0 || loading || loadingEvents"
                        @click="selectRoute(activeRouteIndex - 1)">
                        <ChevronLeft class="h-4 w-4" />
                        <span class="hidden sm:inline">Précédent</span>
                    </button>
                    <span class="min-w-10 text-center text-xs font-semibold text-slate-600">
                        {{ activeRouteIndex + 1 }} / {{ transport.routes.length }}
                    </span>
                    <button type="button"
                        class="inline-flex items-center gap-1 rounded-lg border border-slate-300 px-2 py-1.5 text-xs font-medium text-slate-700 transition hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
                        aria-label="Itinéraire suivant"
                        :disabled="activeRouteIndex >= transport.routes.length - 1 || loading || loadingEvents"
                        @click="selectRoute(activeRouteIndex + 1)">
                        <span class="hidden sm:inline">Suivant</span>
                        <ChevronRight class="h-4 w-4" />
                    </button>
                </div>
            </div>
        </template>

        <div v-if="loading" class="flex min-h-full items-center justify-center">
            <div class="flex items-center gap-3 text-sm text-slate-500">
                <div class="h-5 w-5 animate-spin rounded-full border-2 border-slate-300 border-t-slate-700" />
                Chargement du transport...
            </div>
        </div>

        <div v-else-if="error" class="flex min-h-full flex-col items-center justify-center gap-4 px-6 text-center">
            <div>
                <p class="font-medium text-slate-800">
                    Impossible de charger le transport
                </p>

                <p class="mt-1 text-sm text-slate-500">
                    {{ error }}
                </p>
            </div>

            <button type="button"
                class="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50"
                @click="loadTransport">
                Réessayer
            </button>
        </div>

        <div v-else-if="activeTransport" class="space-y-4 p-4">
            <div v-if="consistencyWarnings.length" role="alert"
                class="flex gap-3 rounded-xl border border-amber-200 bg-amber-50 p-3 text-sm text-amber-800">
                <AlertTriangle class="mt-0.5 h-4 w-4 shrink-0" />
                <ul class="space-y-1">
                    <li v-for="warning in consistencyWarnings" :key="warning">{{ warning }}</li>
                </ul>
            </div>

            <!-- Statut et horaires -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <div class="flex items-center justify-between gap-3">
                    <div class="flex items-center gap-2">
                        <span class="rounded-full px-3 py-1 text-xs font-semibold" :class="statusClasses">
                            {{ statusLabel }}
                        </span>

                        <span class="rounded-full border px-3 py-1 text-xs font-semibold" :class="tripClasses">
                            {{ tripLabel }}
                        </span>

                        <span v-if="routeModeLabel"
                            class="inline-flex items-center gap-1 rounded-full border border-slate-200 bg-slate-50 px-3 py-1 text-xs font-semibold text-slate-600">
                            {{ routeModeLabel }}
                        </span>
                    </div>
                </div>

                <div class="mt-4 grid grid-cols-2 gap-4">
                    <TransportDetailItem v-if="activeTransport.departureStart" label="Départ"
                        :value="formatDateTime(activeTransport.departureStart)" />
                    <TransportDetailItem v-if="activeTransport.arrivalStart" label="Arrivée"
                        :value="formatDateTime(activeTransport.arrivalStart)" />
                    <TransportDetailItem v-if="activeRoute?.loadingDuration != null" label="Chargement"
                        :value="`${activeRoute.loadingDuration} min`" />
                    <TransportDetailItem v-if="activeRoute?.unloadingDuration != null" label="Déchargement"
                        :value="`${activeRoute.unloadingDuration} min`" />
                </div>
            </section>

            <!-- Affectation -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <h3 class="text-sm font-semibold text-slate-900">
                    Affectation
                </h3>

                <div class="mt-4 grid gap-4 sm:grid-cols-2">
                    <TransportDetailBlock title="Chauffeur" :primary="activeTransport.driverName"
                        :secondary="activeTransport.driverEmail" />

                    <TransportDetailBlock title="Donneur d’ordre" :primary="activeTransport.customerName"
                        :secondary="customerAddress" />

                    <TransportDetailBlock title="Tracteur"
                        :primary="activeTransport.tractorRegistration ? formatVehicleRegistration(activeTransport.tractorRegistration) : null" />

                    <TransportDetailBlock title="Semi-remorque"
                        :primary="activeTransport.semiTrailerRegistration ? formatVehicleRegistration(activeTransport.semiTrailerRegistration) : null" />


                </div>
            </section>

            <!-- Itinéraire -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <h3 class="text-sm font-semibold text-slate-900">
                    Itinéraire
                </h3>

                <div v-if="activeRoute" class="mt-4">
                    <div class="grid gap-3 sm:grid-cols-2">
                        <TransportDetailItem v-if="activeRoute.departureStart" label="Départ"
                            :value="formatDateTime(activeRoute.departureStart)" />
                        <TransportDetailItem v-if="activeRoute.arrivalStart" label="Arrivée"
                            :value="formatDateTime(activeRoute.arrivalStart)" />
                    </div>
                    <div class="mt-3 flex gap-3">
                        <div class="mt-1 h-3 w-3 shrink-0 rounded-full bg-emerald-500" />
                        <div class="min-w-0">
                            <p class="text-xs font-medium text-slate-400">Départ</p>
                            <p class="mt-0.5 text-sm font-semibold text-slate-800">{{ activeRoute.originName }}</p>
                            <p class="text-xs text-slate-500">{{ activeRoute.originAddress || "Adresse non renseignée"
                                }}
                            </p>
                        </div>
                    </div>
                    <div class="ml-[5px] h-6 border-l border-dashed border-slate-300" />
                    <div class="flex gap-3">
                        <div class="mt-1 h-3 w-3 shrink-0 rounded-full bg-blue-500" />
                        <div class="min-w-0">
                            <p class="text-xs font-medium text-slate-400">Destination</p>
                            <p class="mt-0.5 text-sm font-semibold text-slate-800">{{ activeRoute.destinationName }}</p>
                            <p class="text-xs text-slate-500">
                                {{ activeRoute.destinationAddress || "Adresse non renseignée" }}
                            </p>
                        </div>
                    </div>
                    <div class="mt-4 grid grid-cols-2 gap-3">
                        <TransportMetricCard label="Distance" :value="formatDistance(activeRoute.distanceMeters)" />
                        <TransportMetricCard label="Durée estimée"
                            :value="formatDurationSeconds(activeRoute.durationSeconds)" />
                    </div>
                </div>

            </section>

            <!-- Carte -->
            <section v-if="activeRoute" class="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
                <div class="border-b border-slate-200 px-4 py-3">
                    <h3 class="text-sm font-semibold text-slate-900">
                        Carte du trajet
                    </h3>
                </div>

                <div class="h-64">
                    <TransportRouteMap :polyline="activeRoute.polyline" :events="eventsForRoute(activeRoute.routeId)" />
                </div>
            </section>

            <!-- Événements -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <div class="flex items-center justify-between">
                    <h3 class="text-sm font-semibold text-slate-900">
                        Événements
                    </h3>

                    <span v-if="loadingEvents" class="text-xs text-slate-500">
                        Chargement...
                    </span>
                    <span v-if="events.length > 0"
                        class="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-600">
                        {{ events.length }}
                    </span>
                </div>

                <p v-if="events.length === 0 && !loadingEvents" class="mt-3 text-sm text-slate-500">
                    Aucun événement assigné à ce transport.
                </p>

                <ul v-else class="mt-4 space-y-2">
                    <li v-for="event in events" :key="event.id"
                        class="flex items-start justify-between gap-3 rounded-xl border border-slate-100 bg-slate-50/60 px-3 py-2.5">
                        <div class="min-w-0">
                            <p class="truncate text-sm font-medium text-slate-900">
                                {{ event.costParameterLabel }}
                            </p>

                            <p class="mt-0.5 flex items-center gap-1 truncate text-xs text-slate-500">
                                <MapPin v-if="event.pointOfInterestLabel" class="h-3.5 w-3.5 shrink-0" />
                                {{ event.pointOfInterestLabel ?? "Sans lieu" }}
                            </p>
                            <p class="mt-1 text-xs text-slate-500">
                                Durée : {{ event.durationMinutes }} min
                            </p>
                        </div>

                        <div class="flex shrink-0 items-start gap-2">
                            <div class="text-right">
                                <span
                                    class="inline-flex rounded-full border border-slate-200 bg-white px-2 py-0.5 text-xs font-medium text-slate-600">
                                    {{ event.tractorId !== null ? "Tracteur" : "Semi-remorque" }}
                                </span>

                                <p class="mt-1 text-xs text-slate-400">
                                    {{ formatDateTime(event.eventDate) }}
                                </p>
                            </div>

                            <button type="button"
                                class="rounded-lg p-1.5 text-blue-600 transition hover:bg-blue-50 disabled:cursor-not-allowed disabled:opacity-50"
                                :aria-label="`Modifier l’événement ${event.costParameterLabel}`"
                                title="Modifier l’événement" :disabled="deletingEvent || loadingEvents"
                                @click="openEditEventModal(event)">
                                <Edit3 class="h-4 w-4" />
                            </button>

                            <button type="button"
                                class="rounded-lg p-1.5 text-red-600 transition hover:bg-red-50 disabled:cursor-not-allowed disabled:opacity-50"
                                :aria-label="`Supprimer l’événement ${event.costParameterLabel}`"
                                title="Supprimer l’événement" :disabled="deletingEvent || loadingEvents"
                                @click="eventToDelete = event">
                                <Trash2 class="h-4 w-4" />
                            </button>
                        </div>
                    </li>
                </ul>
            </section>

            <!-- Coûts -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <h3 class="text-sm font-semibold text-slate-900">
                    Estimation des coûts
                </h3>

                <div class="mt-4 space-y-2">
                    <!-- Véhicule -->
                    <details class="group rounded-lg border border-slate-200">
                        <summary class="flex cursor-pointer list-none items-center justify-between px-4 py-3">
                            <div>
                                <p class="text-sm font-medium text-slate-800">
                                    Véhicule
                                </p>

                                <p class="mt-0.5 text-xs text-slate-500">
                                    {{ activeTransport.costs.vehicle.costs.length }}
                                    {{ activeTransport.costs.vehicle.costs.length > 1 ? "Coûts" : "Coût" }}
                                </p>
                            </div>

                            <div class="flex items-center gap-3">
                                <span class="text-sm font-semibold text-slate-900">
                                    {{ formatCurrency(activeTransport.costs.vehicle.totalCost) }}
                                </span>

                                <svg class="h-4 w-4 text-slate-400 transition-transform group-open:rotate-180"
                                    viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8">
                                    <path d="M5 7.5L10 12.5L15 7.5" stroke-linecap="round" stroke-linejoin="round" />
                                </svg>
                            </div>
                        </summary>

                        <div class="border-t border-slate-100 px-4">
                            <div class="divide-y divide-slate-100">
                                <TransportCostRow v-for="cost in activeTransport.costs.vehicle.costs"
                                    :key="`vehicle-${cost.label}`" :label="cost.label" :amount="cost.amount" />
                            </div>
                        </div>
                    </details>

                    <!-- Chauffeur -->
                    <details class="group rounded-lg border border-slate-200">
                        <summary class="flex cursor-pointer list-none items-center justify-between px-4 py-3">
                            <div>
                                <p class="text-sm font-medium text-slate-800">
                                    Chauffeur
                                </p>

                                <p class="mt-0.5 text-xs text-slate-500">
                                    {{ activeTransport.costs.driver.costs.length }}
                                    {{ activeTransport.costs.driver.costs.length > 1 ? "Coûts" : "Coût" }}
                                </p>
                            </div>

                            <div class="flex items-center gap-3">
                                <span class="text-sm font-semibold text-slate-900">
                                    {{ formatCurrency(activeTransport.costs.driver.totalCost) }}
                                </span>

                                <svg class="h-4 w-4 text-slate-400 transition-transform group-open:rotate-180"
                                    viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8">
                                    <path d="M5 7.5L10 12.5L15 7.5" stroke-linecap="round" stroke-linejoin="round" />
                                </svg>
                            </div>
                        </summary>

                        <div class="border-t border-slate-100 px-4">
                            <div class="divide-y divide-slate-100">
                                <TransportCostRow v-for="cost in activeTransport.costs.driver.costs"
                                    :key="`driver-${cost.label}`" :label="cost.label" :amount="cost.amount" />
                            </div>
                        </div>
                    </details>

                    <!-- Structure -->
                    <details class="group rounded-lg border border-slate-200">
                        <summary class="flex cursor-pointer list-none items-center justify-between px-4 py-3">
                            <div>
                                <p class="text-sm font-medium text-slate-800">
                                    Structure
                                </p>

                                <p class="mt-0.5 text-xs text-slate-500">
                                    {{ activeTransport.costs.structure.costs.length }}
                                    {{ activeTransport.costs.structure.costs.length > 1 ? "Coûts" : "Coût" }}
                                </p>
                            </div>

                            <div class="flex items-center gap-3">
                                <span class="text-sm font-semibold text-slate-900">
                                    {{ formatCurrency(activeTransport.costs.structure.totalCost) }}
                                </span>

                                <svg class="h-4 w-4 text-slate-400 transition-transform group-open:rotate-180"
                                    viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8">
                                    <path d="M5 7.5L10 12.5L15 7.5" stroke-linecap="round" stroke-linejoin="round" />
                                </svg>
                            </div>
                        </summary>

                        <div class="border-t border-slate-100 px-4">
                            <div class="divide-y divide-slate-100">
                                <TransportCostRow v-for="cost in activeTransport.costs.structure.costs"
                                    :key="`structure-${cost.label}`" :label="cost.label" :amount="cost.amount" />
                            </div>
                        </div>
                    </details>

                    <!-- Total général -->
                    <div class="mt-4 flex items-center justify-between rounded-lg bg-slate-900 px-4 py-3 text-white">
                        <span class="text-sm font-medium">
                            Coût total estimé
                        </span>

                        <span class="text-xl font-semibold">
                            {{ formatCurrency(activeTransport.costs.totalCost) }}
                        </span>
                    </div>
                </div>
            </section>

            <!-- Synthèse financière -->
            <section class="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <h3 class="text-sm font-semibold text-slate-900">
                    Synthèse financière
                </h3>

                <div class="mt-3 space-y-2">
                    <!-- Chiffre d'affaires -->
                    <div
                        class="flex items-center justify-between rounded-lg border border-slate-200 bg-slate-50 px-4 py-3">
                        <span class="text-sm font-medium text-slate-700">
                            Chiffre d'affaires
                        </span>

                        <span class="text-base font-semibold text-slate-900">
                            {{ formatCurrency(activeTransport.revenue) }}
                        </span>
                    </div>

                    <!-- Résultat -->
                    <div class="mt-2 flex items-center justify-between rounded-lg border px-4 py-3" :class="activeTransport.revenue - activeTransport.costs.totalCost < 0
                        ? 'border-red-200 bg-red-50'
                        : 'border-emerald-200 bg-emerald-50'">
                        <div>
                            <p class="text-sm font-semibold" :class="activeTransport.revenue - activeTransport.costs.totalCost < 0
                                ? 'text-red-700'
                                : 'text-emerald-700'">
                                Résultat
                            </p>
                        </div>

                        <span class="text-xl font-bold" :class="activeTransport.revenue - activeTransport.costs.totalCost < 0
                            ? 'text-red-600'
                            : 'text-emerald-600'">
                            {{ formatCurrency(activeTransport.revenue - activeTransport.costs.totalCost) }}
                        </span>
                    </div>
                </div>
            </section>
        </div>

        <!-- Actions -->
        <template v-if="activeTransport && !loading" #footer>
            <div class="flex items-center justify-between gap-3">
                <button type="button"
                    class="inline-flex items-center gap-2 rounded-xl border border-red-200 px-4 py-2 text-sm font-medium text-red-600 transition hover:bg-red-50"
                    @click="askDeleteTransport">
                    <Trash2 class="h-4 w-4" />
                    Supprimer
                </button>

                <button type="button"
                    class="inline-flex items-center gap-2 rounded-xl bg-blue-600 px-4 py-2 text-sm font-medium text-white transition hover:bg-blue-700"
                    @click="showEditModal = true">
                    <Edit3 class="h-4 w-4" />
                    Modifier
                </button>
            </div>
        </template>
    </AppDetailDrawer>

    <TransportEditModal :show="showEditModal" :transport="transport" :initial-route-id="activeRoute?.routeId ?? null"
        @close="showEditModal = false" @saved="handleEditSaved" @deleted="handleTransportDeleted" />

    <AssignEventModal :show="showEventModal" :transport="activeTransport" :event="eventToEdit" @close="closeEventModal"
        @saved="handleEventsChanged" />

    <ConfirmDeleteModal :show="eventToDelete !== null" :loading="deletingEvent" title="Supprimer l’événement"
        :message="`Voulez-vous vraiment supprimer l’événement « ${eventToDelete?.costParameterLabel ?? ''} » ? Cette action est irréversible. L’itinéraire sera recalculé si l’événement possède un lieu.`"
        @close="closeDeleteEventModal" @confirm="confirmDeleteEvent" />

    <DeleteTransportModal :show="showDeleteModal" :transport="transport" @close="closeDeleteModal"
        @deleted="handleTransportDeleted" />
</template>