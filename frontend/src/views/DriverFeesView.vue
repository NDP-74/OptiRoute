<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, RefreshCw } from 'lucide-vue-next'
import { getDrivers } from '@/api/driver/driverApi'
import { getDriverFees, type DriverFee } from '@/api/driverFeeApi'
import type { DriverSummary } from '@/models/driver/Driver'
import DriverFeeDayCard from '@/components/fee/DriverFeeDayCard.vue'
import AppDetailDrawer from '@/components/ui/AppDetailDrawer.vue'
import { feeCardClass, feeStatusLabel } from '@/utils/driverFeeDisplay'
import { formatDate, formatDateTime } from '@/utils/formatters'

const drivers = ref<DriverSummary[]>([])
const driverId = ref<number | null>(null)
const now = new Date()
const month = ref(new Date(now.getFullYear(), now.getMonth(), 1))
const fees = ref<DriverFee[]>([])
const loading = ref(false)
const error = ref('')
const selectedDayKey = ref<string | null>(null)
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
const selectedDay = computed(() => days.value.find(day => day.key === selectedDayKey.value) ?? null)
const selectedDriver = computed(() => drivers.value.find(driver => driver.id === driverId.value))

function moveMonth(offset: number) {
    month.value = new Date(month.value.getFullYear(), month.value.getMonth() + offset, 1)
}

async function load() {
    const id = ++requestId
    selectedDayKey.value = null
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
                <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Frais conducteurs</h1>
                <p class="mt-1 text-sm text-slate-500">Comparez les actions estimées et les déclarations du conducteur.</p>
            </div>
            <button type="button" class="inline-flex items-center gap-2 rounded-lg bg-blue-600 px-3 py-2 text-sm font-semibold text-white hover:bg-blue-700" @click="initialize">
                <RefreshCw class="h-4 w-4" aria-hidden="true" /> Actualiser
            </button>
        </header>

        <section class="space-y-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm" aria-labelledby="fees-calendar-title">
            <div>
                <h2 id="fees-calendar-title" class="text-lg font-semibold text-slate-900">Planning des frais</h2>
                <p class="mt-1 text-sm text-slate-500">Cliquez sur une journée pour consulter le détail des frais.</p>
            </div>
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
                <DriverFeeDayCard v-for="day in days" :key="day.key" :day="day" @select="selectedDayKey = $event" />
            </div>
            <div class="flex flex-wrap items-center gap-4 text-xs font-medium text-slate-700">
                <span class="flex items-center gap-2"><span class="h-3.5 w-3.5 rounded-[3px] border border-blue-200 bg-blue-50" aria-hidden="true" />En attente</span>
                <span class="flex items-center gap-2"><span class="h-3.5 w-3.5 rounded-[3px] border border-emerald-200 bg-emerald-50" aria-hidden="true" />Confirmé</span>
                <span class="flex items-center gap-2"><span class="h-3.5 w-3.5 rounded-[3px] border border-red-200 bg-red-50" aria-hidden="true" />Décliné</span>
                <span class="flex items-center gap-2"><span class="h-3.5 w-3.5 rounded-[3px] border border-violet-200 bg-violet-50" aria-hidden="true" />Ajouté par le conducteur</span>
            </div>
        </section>

        <AppDetailDrawer :open="selectedDay !== null" title="Frais de la journée" @close="selectedDayKey = null">
            <template #header>
                <div class="min-w-0">
                    <p class="text-xs font-medium uppercase tracking-wide text-blue-600">Frais de la journée</p>
                    <h2 class="mt-1 text-xl font-bold text-slate-900">{{ selectedDay ? formatDate(selectedDay.key) : '' }}</h2>
                    <p v-if="selectedDriver" class="mt-1 text-sm text-slate-500">{{ selectedDriver.firstName }} {{ selectedDriver.lastName }}</p>
                </div>
            </template>
            <div v-if="selectedDay" class="space-y-3 p-6">
                <p class="text-sm text-slate-500">{{ selectedDay.fees.length }} frais</p>
                <article v-for="fee in selectedDay.fees" :key="fee.id" class="rounded-xl border p-4 text-sm" :class="feeCardClass(fee)">
                    <h3 class="break-words font-semibold">{{ fee.label }}</h3>
                    <p class="mt-1">{{ feeStatusLabel(fee) }}<span v-if="fee.overdue"> · En retard</span></p>
                    <p class="mt-2 text-xs">Créé le {{ formatDateTime(fee.createdAt) }}</p>
                    <p v-if="fee.status === 'PENDING'" class="mt-1 text-xs">Échéance : {{ formatDateTime(fee.dueAt) }}</p>
                </article>
            </div>
        </AppDetailDrawer>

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
