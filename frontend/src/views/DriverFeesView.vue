<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, RefreshCw } from 'lucide-vue-next'
import { getDrivers } from '@/api/driver/driverApi'
import { getDriverFees, type DriverFee, type FeeStatus } from '@/api/driverFeeApi'
import type { DriverSummary } from '@/models/driver/Driver'

const drivers = ref<DriverSummary[]>([])
const driverId = ref<number | null>(null)
const now = new Date()
const month = ref(new Date(now.getFullYear(), now.getMonth(), 1))
const fees = ref<DriverFee[]>([])
const loading = ref(false)
const error = ref('')
let requestId = 0

const monthKey = computed(() => `${month.value.getFullYear()}-${String(month.value.getMonth() + 1).padStart(2, '0')}`)
const monthLabel = computed(() => new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(month.value))
const days = computed(() => Array.from(
    { length: new Date(month.value.getFullYear(), month.value.getMonth() + 1, 0).getDate() },
    (_, index) => {
        const date = new Date(month.value.getFullYear(), month.value.getMonth(), index + 1)
        const key = `${monthKey.value}-${String(index + 1).padStart(2, '0')}`
        return { key, number: index + 1, weekday: new Intl.DateTimeFormat('fr-FR', { weekday: 'short' }).format(date),
            fees: fees.value.filter(fee => fee.actionDate === key) }
    },
))
const summary = computed(() => {
    const groups = new Map<number, { id: number; label: string; estimated: number; confirmed: number; denied: number; pending: number; declared: number }>()
    for (const fee of fees.value) {
        const group = groups.get(fee.costParameterId) ?? { id: fee.costParameterId, label: fee.label, estimated: 0, confirmed: 0, denied: 0, pending: 0, declared: 0 }
        if (fee.origin === 'ESTIMATED') {
            group.estimated++
            if (fee.status === 'CONFIRMED') group.confirmed++
            else if (fee.status === 'DENIED') group.denied++
            else group.pending++
        } else group.declared++
        groups.set(fee.costParameterId, group)
    }
    return [...groups.values()].sort((a, b) => a.label.localeCompare(b.label, 'fr'))
})
const labels: Record<FeeStatus, string> = { PENDING: 'En attente', CONFIRMED: 'Confirmé', DENIED: 'Décliné' }

function moveMonth(offset: number) {
    month.value = new Date(month.value.getFullYear(), month.value.getMonth() + offset, 1)
}

async function load() {
    const id = ++requestId
    if (driverId.value === null) {
        fees.value = []
        loading.value = false
        return
    }
    loading.value = true
    error.value = ''
    fees.value = []
    try {
        const result = await getDriverFees(driverId.value, monthKey.value)
        if (id === requestId) fees.value = result
    } catch {
        if (id === requestId) {
            fees.value = []
            error.value = 'Impossible de charger les frais. Réessayez.'
        }
    } finally {
        if (id === requestId) loading.value = false
    }
}

async function initialize() {
    loading.value = true
    error.value = ''
    try {
        drivers.value = await getDrivers()
        if (driverId.value === null && drivers.value.length) driverId.value = drivers.value[0]!.id
        else await load()
    } catch {
        error.value = 'Impossible de charger les conducteurs. Réessayez.'
        loading.value = false
    }
}

watch([driverId, monthKey], load)
onMounted(initialize)
</script>

<template>
    <div class="w-full max-w-7xl space-y-6">
        <header class="flex flex-wrap items-start justify-between gap-4">
            <div>
                <p class="text-sm font-semibold text-blue-600">Ressources humaines</p>
                <h1 class="mt-1 text-2xl font-bold text-slate-900">Frais conducteurs</h1>
                <p class="mt-1 text-sm text-slate-500">Comparez les actions estimées et les déclarations du conducteur.</p>
            </div>
            <button type="button" class="inline-flex items-center gap-2 rounded-xl border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50" @click="initialize">
                <RefreshCw class="h-4 w-4" /> Actualiser
            </button>
        </header>

        <section class="space-y-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
            <div class="flex flex-wrap items-end justify-between gap-4">
                <label class="block text-sm font-medium text-slate-700">Conducteur
                    <select v-model="driverId" class="mt-1 block min-w-56 rounded-xl border border-slate-300 bg-white px-3 py-2">
                        <option :value="null" disabled>Choisir un conducteur</option>
                        <option v-for="driver in drivers" :key="driver.id" :value="driver.id">{{ driver.lastName }} {{ driver.firstName }}</option>
                    </select>
                </label>
                <div class="flex items-center gap-2">
                    <button type="button" class="rounded-lg border border-slate-300 p-2 hover:bg-slate-50" aria-label="Mois précédent" @click="moveMonth(-1)"><ChevronLeft class="h-5 w-5" /></button>
                    <span class="min-w-36 text-center text-sm font-semibold capitalize text-slate-800" aria-live="polite">{{ monthLabel }}</span>
                    <button type="button" class="rounded-lg border border-slate-300 p-2 hover:bg-slate-50" aria-label="Mois suivant" @click="moveMonth(1)"><ChevronRight class="h-5 w-5" /></button>
                </div>
            </div>
            <p v-if="error" role="alert" class="rounded-lg bg-red-50 p-3 text-sm text-red-700">{{ error }}</p>
            <p v-else-if="loading" class="py-8 text-center text-sm text-slate-500">Chargement des frais...</p>
            <p v-else-if="!drivers.length" class="py-8 text-center text-sm text-slate-500">Aucun conducteur disponible.</p>
            <div v-else class="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-7">
                <article v-for="day in days" :key="day.key" class="min-h-28 rounded-xl border border-slate-200 bg-slate-50 p-2">
                    <h2 class="mb-2 text-xs font-semibold capitalize text-slate-600">{{ day.weekday }} {{ day.number }}</h2>
                    <div v-for="fee in day.fees" :key="fee.id" class="mb-1 rounded-lg border px-2 py-1.5 text-xs"
                        :class="fee.status === 'DENIED' || fee.origin === 'DRIVER' ? 'border-amber-200 bg-amber-50 text-amber-900' : fee.status === 'PENDING' ? 'border-blue-200 bg-blue-50 text-blue-900' : 'border-emerald-200 bg-emerald-50 text-emerald-900'">
                        <p class="break-words font-semibold">{{ fee.label }}</p>
                        <p>{{ fee.origin === 'DRIVER' ? 'Ajout conducteur' : labels[fee.status] }}<span v-if="fee.overdue"> · En retard</span></p>
                    </div>
                </article>
            </div>
            <p class="text-xs text-slate-500">Bleu : en attente · Vert : confirmé · Orange : décliné ou ajouté par le conducteur</p>
        </section>

        <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
            <h2 class="text-lg font-semibold text-slate-900">Résumé du mois</h2>
            <p v-if="!summary.length" class="mt-3 text-sm text-slate-500">Aucune action pour ce mois.</p>
            <div v-else class="mt-3 overflow-x-auto">
                <table class="w-full min-w-[600px] text-left text-sm">
                    <thead class="text-slate-500"><tr><th class="p-2">Action</th><th class="p-2">Estimées</th><th class="p-2">Confirmées</th><th class="p-2">Déclinées</th><th class="p-2">En attente</th><th class="p-2">Ajoutées</th></tr></thead>
                    <tbody><tr v-for="item in summary" :key="item.id" class="border-t border-slate-100 text-slate-700">
                        <th class="p-2 font-medium">{{ item.label }}</th><td class="p-2">{{ item.estimated }}</td><td class="p-2">{{ item.confirmed }}</td><td class="p-2">{{ item.denied }}</td><td class="p-2">{{ item.pending }}</td><td class="p-2">{{ item.declared }}</td>
                    </tr></tbody>
                </table>
            </div>
        </section>
    </div>
</template>
