<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { isAxiosError } from 'axios'
import FullCalendar from '@fullcalendar/vue3'
import dayGridPlugin from '@fullcalendar/daygrid'
import frLocale from '@fullcalendar/core/locales/fr'
import type { CalendarOptions, EventClickArg } from '@fullcalendar/core'
import { getApiErrorMessage } from '@/api/utils'
import {
    createAbsenceType, decideAbsenceRequest, getAbsenceRequests, getAbsenceTypes, setAbsenceTypeActive,
    type AbsenceRequest, type AbsenceStatus, type AbsenceType,
} from '@/api/absenceApi'
import { formatDate, formatDateTime } from '@/utils/formatters'
import { absenceCalendarEvents } from '@/utils/absenceCalendar'
import AppModal from '@/components/ui/AppModal.vue'

type Tab = 'requests' | 'calendar' | 'types'
const tab = ref<Tab>('requests')
const tabs: { id: Tab, label: string }[] = [
    { id: 'requests', label: 'Demandes' },
    { id: 'calendar', label: 'Calendrier' },
    { id: 'types', label: 'Types de congés' },
]
const statusLabels: Record<AbsenceStatus, string> = {
    PENDING: 'En attente', APPROVED: 'Validée', REJECTED: 'Refusée', CANCELLED: 'Annulée',
}
const types = ref<AbsenceType[]>([])
const requests = ref<AbsenceRequest[]>([])
const loading = ref(true)
const loadError = ref('')
const message = ref('')
const error = ref('')
const busy = ref(false)
const statusFilter = ref<AbsenceStatus | 'ALL'>('ALL')
const driverFilter = ref<number | 'ALL'>('ALL')
const requestDrivers = computed(() => [...new Map(requests.value.map(item => [
    item.driverId, { id: item.driverId, name: `${item.driverLastName} ${item.driverFirstName}` },
])).values()].sort((a, b) => a.name.localeCompare(b.name, 'fr')))
const visibleRequests = computed(() => requests.value.filter(item =>
    (statusFilter.value === 'ALL' || item.status === statusFilter.value)
    && (driverFilter.value === 'ALL' || item.driverId === driverFilter.value)))
const typeName = ref('')
const typePaid = ref(false)
const selected = ref<AbsenceRequest | null>(null)
const decisionChoice = ref<'APPROVED' | 'REJECTED' | null>(null)
const decisionReason = ref('')
const decisionError = ref('')
const needsRefresh = ref(false)

const calendarOptions = computed<CalendarOptions>(() => ({
    plugins: [dayGridPlugin],
    initialView: 'dayGridMonth',
    locale: frLocale,
    firstDay: 1,
    height: 'auto',
    eventInteractive: true,
    headerToolbar: { left: 'prev,next today', center: 'title', right: '' },
    events: absenceCalendarEvents(requests.value),
    eventClick: (event: EventClickArg) => {
        selected.value = requests.value.find(item => String(item.id) === event.event.id) ?? null
        decisionChoice.value = null
        decisionError.value = ''
    },
}))

async function load() {
    loading.value = true
    loadError.value = ''
    try {
        const [typeData, requestData] = await Promise.all([getAbsenceTypes(), getAbsenceRequests()])
        types.value = typeData
        requests.value = requestData
        needsRefresh.value = false
    } catch (e) {
        loadError.value = getApiErrorMessage(e, 'Impossible de charger les congés.')
    } finally {
        loading.value = false
    }
}

async function refreshRequests() {
    if (busy.value) return
    busy.value = true
    error.value = ''
    decisionError.value = ''
    try {
        requests.value = await getAbsenceRequests()
        selected.value = null
        needsRefresh.value = false
        message.value = 'Demandes actualisées.'
    } catch (e) {
        const text = getApiErrorMessage(e, 'Impossible d’actualiser les demandes.')
        if (selected.value) decisionError.value = text
        else error.value = text
    } finally {
        busy.value = false
    }
}

function openDecision(item: AbsenceRequest, choice: 'APPROVED' | 'REJECTED') {
    selected.value = item
    decisionChoice.value = choice
    decisionReason.value = ''
    decisionError.value = ''
}

async function submitDecision() {
    if (busy.value || needsRefresh.value || !selected.value || !decisionChoice.value) return
    busy.value = true
    decisionError.value = ''
    try {
        const updated = await decideAbsenceRequest(selected.value.id, decisionChoice.value,
            decisionChoice.value === 'REJECTED' ? decisionReason.value.trim() || null : null)
        requests.value = requests.value.map(item => item.id === updated.id ? updated : item)
        selected.value = null
        message.value = updated.status === 'APPROVED' ? 'Demande acceptée.' : 'Demande refusée.'
    } catch (e) {
        if (isAxiosError(e) && e.response && e.response.status < 500 && e.response.status !== 409) {
            decisionError.value = getApiErrorMessage(e, 'Impossible de traiter cette demande.')
        } else {
            needsRefresh.value = true
            decisionError.value = isAxiosError(e) && e.response?.status === 409
                ? getApiErrorMessage(e, 'La demande a changé. Actualisez la liste.')
                : 'La décision n’a pas pu être confirmée. Actualisez la liste avant de réessayer.'
        }
    } finally {
        busy.value = false
    }
}

async function addType() {
    if (busy.value || !typeName.value.trim()) return
    busy.value = true
    error.value = ''
    message.value = ''
    try {
        const created = await createAbsenceType(typeName.value.trim(), typePaid.value)
        types.value = [...types.value, created].sort((a, b) => a.name.localeCompare(b.name, 'fr'))
        typeName.value = ''
        typePaid.value = false
        message.value = 'Type de congés créé.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible de créer ce type.')
    } finally {
        busy.value = false
    }
}

async function toggleType(type: AbsenceType) {
    if (busy.value) return
    busy.value = true
    error.value = ''
    message.value = ''
    try {
        const updated = await setAbsenceTypeActive(type.id, !type.active)
        types.value = types.value.map(item => item.id === updated.id ? updated : item)
        message.value = updated.active ? 'Type réactivé.' : 'Type désactivé.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible de modifier ce type.')
    } finally {
        busy.value = false
    }
}

onMounted(load)
</script>

<template>
    <div class="w-full max-w-6xl space-y-6">
        <header>
            <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Gestion des congés</h1>
            <p class="mt-1 text-sm text-slate-500">Gérez les types et les demandes des conducteurs.</p>
        </header>
        <p v-if="loading" role="status" class="text-sm text-slate-500">Chargement…</p>
        <div v-else-if="loadError" role="alert" class="rounded-xl bg-red-50 p-4 text-sm text-red-700">
            {{ loadError }} <button type="button" class="ml-2 font-semibold underline" @click="load">Réessayer</button>
        </div>
        <template v-else>
            <nav aria-label="Gestion des congés" class="flex flex-wrap gap-2 border-b border-slate-200">
                <button v-for="item in tabs" :key="item.id" type="button"
                    class="border-b-2 px-4 py-3 text-sm font-medium"
                    :class="tab === item.id ? 'border-blue-600 text-blue-700' : 'border-transparent text-slate-500 hover:text-slate-800'"
                    :aria-current="tab === item.id ? 'page' : undefined"
                    @click="tab = item.id; message = ''; error = ''">{{ item.label }}</button>
            </nav>
            <p v-if="message" role="status" class="rounded-lg bg-green-50 p-3 text-sm text-green-700">{{ message }}</p>
            <p v-if="error" role="alert" class="rounded-lg bg-red-50 p-3 text-sm text-red-700">{{ error }}</p>
            <section v-if="tab === 'requests'" class="space-y-4">
                <div class="flex flex-wrap items-end gap-3">
                    <label class="label">Conducteur
                        <select v-model="driverFilter" class="field">
                            <option value="ALL">Tous les conducteurs</option>
                            <option v-for="driver in requestDrivers" :key="driver.id" :value="driver.id">{{ driver.name }}</option>
                        </select>
                    </label>
                    <label class="label">Statut
                        <select v-model="statusFilter" class="field">
                            <option value="ALL">Tous les statuts</option>
                            <option v-for="(label, status) in statusLabels" :key="status" :value="status">{{ label }}</option>
                        </select>
                    </label>
                    <button class="secondary" type="button" :disabled="busy" @click="refreshRequests">Actualiser les demandes</button>
                </div>
                <p v-if="needsRefresh" role="status" class="text-sm text-amber-700">Actualisez les demandes avant une nouvelle décision.</p>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600"><tr><th>Conducteur</th><th>Type</th><th>Dates incluses</th><th>Statut</th><th>Demandée le</th><th>Décision</th><th><span class="sr-only">Actions</span></th></tr></thead>
                        <tbody>
                            <tr v-for="item in visibleRequests" :key="item.id" class="border-t border-slate-100">
                                <td>{{ item.driverLastName }} {{ item.driverFirstName }}</td><td>{{ item.absenceTypeName }}</td>
                                <td>{{ formatDate(item.startDate) }} {{ item.startPart === 'MORNING' ? 'matin' : 'après-midi' }} – {{ formatDate(item.endDate) }} {{ item.endPart === 'MORNING' ? 'matin' : 'après-midi' }}</td>
                                <td>{{ statusLabels[item.status] }}</td><td>{{ formatDateTime(item.createdAt) }}</td>
                                <td>
                                    <span v-if="item.decidedAt">{{ formatDateTime(item.decidedAt) }}</span><span v-else>—</span>
                                    <p v-if="item.decidedByLogin" class="mt-1 text-slate-500">Par {{ item.decidedByLogin }}</p>
                                    <p v-if="item.decisionReason" class="mt-1 text-slate-500">{{ item.decisionReason }}</p>
                                </td>
                                <td><div v-if="item.status === 'PENDING'" class="flex gap-2">
                                    <button type="button" class="primary" :disabled="needsRefresh" @click="openDecision(item, 'APPROVED')">Accepter</button>
                                    <button type="button" class="secondary" :disabled="needsRefresh" @click="openDecision(item, 'REJECTED')">Refuser</button>
                                </div></td>
                            </tr>
                        </tbody>
                    </table>
                    <p v-if="!visibleRequests.length" class="p-5 text-sm text-slate-500">Aucune demande à afficher.</p>
                </div>
            </section>
            <section v-else-if="tab === 'calendar'" class="space-y-4">
                <p class="text-sm text-slate-600">En attente : orange · Validée : vert. Cliquez sur un congé pour voir son détail.</p>
                <button class="secondary" type="button" :disabled="busy" @click="refreshRequests">Actualiser les demandes</button>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white p-4">
                    <FullCalendar :options="calendarOptions" />
                </div>
            </section>
            <section v-else class="space-y-4">
                <div class="rounded-xl border border-slate-200 bg-white p-5">
                    <h2 class="font-semibold text-slate-900">Créer un type de congés</h2>
                    <form class="mt-4 flex flex-wrap items-end gap-3" @submit.prevent="addType">
                        <label class="label">Libellé<input v-model="typeName" class="field" type="text" maxlength="100" required /></label>
                        <label class="flex items-center gap-2 text-sm text-slate-700"><input v-model="typePaid" type="checkbox" /> Congés rémunéré</label>
                        <button class="primary" type="submit" :disabled="busy || !typeName.trim()">Créer</button>
                    </form>
                </div>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600"><tr><th>Libellé</th><th>Congés rémunéré</th><th>Statut</th><th><span class="sr-only">Action</span></th></tr></thead>
                        <tbody><tr v-for="type in types" :key="type.id" class="border-t border-slate-100">
                            <td>{{ type.name }}</td><td>{{ type.paid ? 'Oui' : 'Non' }}</td><td>{{ type.active ? 'Actif' : 'Inactif' }}</td>
                            <td><button class="secondary" type="button" :disabled="busy" @click="toggleType(type)">{{ type.active ? 'Désactiver' : 'Réactiver' }}</button></td>
                        </tr></tbody>
                    </table>
                    <p v-if="!types.length" class="p-5 text-sm text-slate-500">Aucun type de congés créé.</p>
                </div>
            </section>
        </template>
        <AppModal :show="selected !== null" panel-class="max-w-lg" @close="!busy && (selected = null)">
            <form v-if="selected" class="space-y-4" @submit.prevent="submitDecision">
                <h2 class="text-lg font-semibold text-slate-900">{{ decisionChoice === 'APPROVED' ? 'Accepter la demande' : decisionChoice === 'REJECTED' ? 'Refuser la demande' : 'Détail du congé' }}</h2>
                <p class="text-sm text-slate-600">
                    {{ selected.driverFirstName }} {{ selected.driverLastName }} · {{ selected.absenceTypeName }} · {{ statusLabels[selected.status] }}<br />
                    Du {{ formatDate(selected.startDate) }} {{ selected.startPart === 'MORNING' ? 'matin' : 'après-midi' }}
                    au {{ formatDate(selected.endDate) }} {{ selected.endPart === 'MORNING' ? 'matin' : 'après-midi' }}
                </p>
                <label v-if="decisionChoice === 'REJECTED'" class="label">Motif du refus (facultatif, visible par le conducteur)
                    <textarea v-model="decisionReason" class="field resize-y" rows="3" maxlength="500" :disabled="busy || needsRefresh" />
                </label>
                <p v-if="decisionError" role="alert" class="rounded-lg bg-red-50 p-3 text-sm text-red-700">{{ decisionError }}</p>
                <div class="flex flex-wrap justify-end gap-2">
                    <button class="secondary" type="button" :disabled="busy" @click="selected = null">Fermer</button>
                    <button v-if="needsRefresh" class="primary" type="button" :disabled="busy" @click="refreshRequests">Actualiser les demandes</button>
                    <template v-else-if="selected.status === 'PENDING' && !decisionChoice">
                        <button class="primary" type="button" :disabled="busy" @click="openDecision(selected, 'APPROVED')">Accepter</button>
                        <button class="secondary" type="button" :disabled="busy" @click="openDecision(selected, 'REJECTED')">Refuser</button>
                    </template>
                    <button v-else-if="decisionChoice" class="primary" type="submit" :disabled="busy">{{ busy ? 'Enregistrement…' : 'Confirmer' }}</button>
                </div>
            </form>
        </AppModal>
    </div>
</template>

<style scoped>
.label { display: flex; flex-direction: column; gap: .25rem; font-size: .875rem; font-weight: 500; color: #334155; }
.field { border: 1px solid #cbd5e1; border-radius: .5rem; background: white; padding: .5rem .75rem; font-size: .875rem; color: #0f172a; }
.primary { border-radius: .5rem; background: #2563eb; padding: .5rem .75rem; font-size: .875rem; font-weight: 600; color: white; }
.primary:hover { background: #1d4ed8; }
.secondary { border: 1px solid #cbd5e1; border-radius: .5rem; padding: .4rem .65rem; font-size: .875rem; color: #334155; }
button:disabled { cursor: not-allowed; opacity: .5; }
th, td { padding: .75rem 1rem; vertical-align: middle; }
</style>
