<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { isAxiosError } from 'axios'
import { RouterLink } from 'vue-router'
import { RefreshCw } from 'lucide-vue-next'
import { getApiErrorMessage } from '@/api/utils'
import {
    decideAbsenceRequest, getAbsenceRequests,
    type AbsenceRequest, type AbsenceStatus,
} from '@/api/absenceApi'
import { formatDate, formatDateTime } from '@/utils/formatters'
import { getDrivers } from '@/api/driver/driverApi'
import type { DriverSummary } from '@/models/driver/Driver'
import AbsenceMonthGrid from '@/components/absence/AbsenceMonthGrid.vue'
import AppModal from '@/components/ui/AppModal.vue'
import { useNotification } from '@/composables/useNotification'

const notification = useNotification()
const statusLabels: Record<AbsenceStatus, string> = {
    PENDING: 'En attente', APPROVED: 'Validée', REJECTED: 'Refusée', CANCELLED: 'Annulée',
}
const requests = ref<AbsenceRequest[]>([])
const drivers = ref<DriverSummary[]>([])
const loading = ref(true)
const loadFailed = ref(false)
const busy = ref(false)
const statusFilter = ref<AbsenceStatus | 'ALL'>('PENDING')
const driverFilter = ref<number | 'ALL'>('ALL')
const requestDrivers = computed(() => [...new Map(requests.value.map(item => [
    item.driverId, { id: item.driverId, name: `${item.driverLastName} ${item.driverFirstName}` },
])).values()].sort((a, b) => a.name.localeCompare(b.name, 'fr')))
const visibleRequests = computed(() => requests.value.filter(item =>
    (statusFilter.value === 'ALL' || item.status === statusFilter.value)
    && (driverFilter.value === 'ALL' || item.driverId === driverFilter.value)))
const selected = ref<AbsenceRequest | null>(null)
const decisionChoice = ref<'APPROVED' | 'REJECTED' | null>(null)
const decisionReason = ref('')
const needsRefresh = ref(false)

function showRequest(request: AbsenceRequest) {
    if (busy.value) return
    selected.value = request
    decisionChoice.value = null
}

async function load() {
    loading.value = true
    loadFailed.value = false
    try {
        const [requestData, driverData] = await Promise.all([getAbsenceRequests(), getDrivers()])
        requests.value = requestData
        drivers.value = driverData
        needsRefresh.value = false
    } catch (e) {
        loadFailed.value = true
        notification.error('Chargement impossible', getApiErrorMessage(e, 'Impossible de charger les congés.'))
    } finally {
        loading.value = false
    }
}

async function refreshRequests() {
    if (busy.value) return
    busy.value = true
    try {
        const [requestData, driverData] = await Promise.all([getAbsenceRequests(), getDrivers()])
        requests.value = requestData
        drivers.value = driverData
        selected.value = null
        needsRefresh.value = false
        notification.success('Congés actualisés', 'Les demandes et le calendrier ont été actualisés.')
    } catch (e) {
        notification.error('Actualisation impossible', getApiErrorMessage(e, 'Impossible d’actualiser les demandes.'))
    } finally {
        busy.value = false
    }
}

function openDecision(item: AbsenceRequest, choice: 'APPROVED' | 'REJECTED') {
    selected.value = item
    decisionChoice.value = choice
    decisionReason.value = ''
}

async function submitDecision() {
    if (busy.value || needsRefresh.value || !selected.value || !decisionChoice.value) return
    busy.value = true
    try {
        const updated = await decideAbsenceRequest(selected.value.id, decisionChoice.value,
            decisionChoice.value === 'REJECTED' ? decisionReason.value.trim() || null : null)
        requests.value = requests.value.map(item => item.id === updated.id ? updated : item)
        selected.value = null
        notification.success(updated.status === 'APPROVED' ? 'Demande acceptée.' : 'Demande refusée.')
    } catch (e) {
        if (isAxiosError(e) && e.response && e.response.status < 500 && e.response.status !== 409) {
            notification.error('Décision impossible', getApiErrorMessage(e, 'Impossible de traiter cette demande.'))
        } else {
            needsRefresh.value = true
            const text = isAxiosError(e) && e.response?.status === 409
                ? getApiErrorMessage(e, 'La demande a changé. Actualisez la liste.')
                : 'La décision n’a pas pu être confirmée. Actualisez la liste avant de réessayer.'
            notification.warning('Actualisation nécessaire', text)
        }
    } finally {
        busy.value = false
    }
}

onMounted(load)
</script>

<template>
    <div class="w-full max-w-7xl space-y-6">
        <header class="flex flex-wrap items-start justify-between gap-4">
            <div>
                <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Gestion des congés</h1>
                <p class="mt-1 text-sm text-slate-500">Gérez les demandes des conducteurs. Les types de congés sont
                    configurés dans
                    <RouterLink to="/tools/settings" class="text-blue-700 underline">les paramètres</RouterLink>.
                </p>
            </div>
            <button class="primary inline-flex items-center gap-2" type="button" :disabled="loading || busy"
                @click="loadFailed ? load() : refreshRequests()">
                <RefreshCw :size="16" :class="{ 'animate-spin': busy }" aria-hidden="true" />
                {{ busy ? 'Actualisation…' : 'Actualiser' }}
            </button>
        </header>
        <p v-if="loading" role="status" class="text-sm text-slate-500">Chargement…</p>
        <template v-else-if="!loadFailed">
            <AbsenceMonthGrid :requests="requests" :drivers="drivers" @select="showRequest" />
            <section class="space-y-4 border-t border-slate-200 pt-6" aria-labelledby="requests-title">
                <div>
                    <h2 id="requests-title" class="text-lg font-semibold text-slate-900">Demandes de congés</h2>
                    <p class="mt-1 text-sm text-slate-500">Traitez les demandes en attente ou consultez les autres
                        statuts avec les filtres. La liste couvre toutes les périodes.</p>
                </div>
                <div class="flex flex-wrap items-end gap-3">
                    <label class="label">Conducteur
                        <select v-model="driverFilter" class="field">
                            <option value="ALL">Tous les conducteurs</option>
                            <option v-for="driver in requestDrivers" :key="driver.id" :value="driver.id">
                                {{ driver.name }}</option>
                        </select>
                    </label>
                    <label class="label">Statut
                        <select v-model="statusFilter" class="field">
                            <option value="ALL">Tous les statuts</option>
                            <option v-for="(label, status) in statusLabels" :key="status" :value="status">{{ label }}
                            </option>
                        </select>
                    </label>
                </div>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600">
                            <tr>
                                <th>Conducteur</th>
                                <th>Type</th>
                                <th>Dates incluses</th>
                                <th>Statut</th>
                                <th>Demandée le</th>
                                <th>Motif du refus</th>
                                <th><span class="sr-only">Actions</span></th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="item in visibleRequests" :key="item.id" class="border-t border-slate-100">
                                <td>{{ item.driverLastName }} {{ item.driverFirstName }}</td>
                                <td>{{ item.absenceTypeName }}</td>
                                <td>{{ formatDate(item.startDate) }}
                                    {{ item.startPart === 'MORNING' ? 'matin' : 'après-midi' }} –
                                    {{ formatDate(item.endDate) }}
                                    {{ item.endPart === 'MORNING' ? 'matin' : 'après-midi' }}</td>
                                <td>{{ statusLabels[item.status] }}</td>
                                <td>{{ formatDateTime(item.createdAt) }}</td>
                                <td>{{ item.decisionReason || '—' }}</td>
                                <td>
                                    <div v-if="item.status === 'PENDING'" class="flex gap-2">
                                        <button type="button" class="primary" :disabled="busy || needsRefresh"
                                            @click="openDecision(item, 'APPROVED')">Accepter</button>
                                        <button type="button" class="secondary" :disabled="busy || needsRefresh"
                                            @click="openDecision(item, 'REJECTED')">Refuser</button>
                                    </div>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                    <p v-if="!visibleRequests.length" class="p-5 text-sm text-slate-500">Aucune demande à afficher.</p>
                </div>
            </section>
        </template>
        <AppModal :show="selected !== null" panel-class="max-w-lg" @close="!busy && (selected = null)">
            <form v-if="selected" class="space-y-4" @submit.prevent="submitDecision">
                <h2 class="text-lg font-semibold text-slate-900">
                    {{ decisionChoice === 'APPROVED' ? 'Accepter la demande' : decisionChoice === 'REJECTED' ? 'Refuser la demande' : 'Détail du congé' }}
                </h2>
                <p class="text-sm text-slate-600">
                    {{ selected.driverFirstName }} {{ selected.driverLastName }} · {{ selected.absenceTypeName }} ·
                    {{ statusLabels[selected.status] }}<br />
                    Du {{ formatDate(selected.startDate) }}
                    {{ selected.startPart === 'MORNING' ? 'matin' : 'après-midi' }}
                    au {{ formatDate(selected.endDate) }} {{ selected.endPart === 'MORNING' ? 'matin' : 'après-midi' }}
                </p>
                <label v-if="decisionChoice === 'REJECTED'" class="label">Motif du refus (facultatif, visible par le
                    conducteur)
                    <textarea v-model="decisionReason" class="field resize-y" rows="3" maxlength="500"
                        :disabled="busy || needsRefresh" />
                </label>
                <div class="flex flex-wrap justify-end gap-2">
                    <button class="secondary" type="button" :disabled="busy" @click="selected = null">Fermer</button>
                    <button v-if="needsRefresh" class="primary inline-flex items-center gap-2" type="button"
                        :disabled="busy" @click="refreshRequests">
                        <RefreshCw :size="16" aria-hidden="true" />
                        {{ busy ? 'Actualisation…' : 'Actualiser les congés' }}
                    </button>
                    <template v-else-if="selected.status === 'PENDING' && !decisionChoice">
                        <button class="primary" type="button" :disabled="busy"
                            @click="openDecision(selected, 'APPROVED')">Accepter</button>
                        <button class="secondary" type="button" :disabled="busy"
                            @click="openDecision(selected, 'REJECTED')">Refuser</button>
                    </template>
                    <button v-else-if="decisionChoice" class="primary" type="submit"
                        :disabled="busy">{{ busy ? 'Enregistrement…' : 'Confirmer' }}</button>
                </div>
            </form>
        </AppModal>
    </div>
</template>

<style scoped>
.label {
    display: flex;
    flex-direction: column;
    gap: .25rem;
    font-size: .875rem;
    font-weight: 500;
    color: #334155;
}

.field {
    border: 1px solid #cbd5e1;
    border-radius: .5rem;
    background: white;
    padding: .5rem .75rem;
    font-size: .875rem;
    color: #0f172a;
}

.primary {
    border-radius: .5rem;
    background: #2563eb;
    padding: .5rem .75rem;
    font-size: .875rem;
    font-weight: 600;
    color: white;
}

.primary:hover {
    background: #1d4ed8;
}

.secondary {
    border: 1px solid #cbd5e1;
    border-radius: .5rem;
    padding: .4rem .65rem;
    font-size: .875rem;
    color: #334155;
}

button:disabled {
    cursor: not-allowed;
    opacity: .5;
}

th,
td {
    padding: .75rem 1rem;
    vertical-align: middle;
}
</style>
