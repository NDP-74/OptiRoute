<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { isAxiosError } from 'axios'
import { getDrivers } from '@/api/driver/driverApi'
import { getApiErrorMessage } from '@/api/utils'
import {
    associateAbsenceTypeBalance, createAbsenceType, createLeaveAccount, decideAbsenceRequest,
    getAbsenceRequests, getAbsenceTypes, getDecisionPreview, getLeaveAccounts,
    setAbsenceTypeActive, updateLeaveBalance,
    type AbsenceRequest, type AbsenceStatus, type AbsenceType, type BalanceKind, type DecisionPreview, type LeaveAccount,
} from '@/api/absenceApi'
import type { DriverSummary } from '@/models/driver/Driver'
import { formatDate, formatDateTime, formatNumber } from '@/utils/formatters'
import AppModal from '@/components/ui/AppModal.vue'

type Tab = 'requests' | 'balances' | 'types'
const tab = ref<Tab>('requests')
const tabs: { id: Tab, label: string }[] = [
    { id: 'requests', label: 'Demandes' },
    { id: 'balances', label: 'Soldes' },
    { id: 'types', label: "Types d’absence" },
]
const statusLabels: Record<AbsenceStatus, string> = {
    PENDING: 'En attente', APPROVED: 'Validée', REJECTED: 'Refusée', CANCELLED: 'Annulée',
}
const types = ref<AbsenceType[]>([])
const requests = ref<AbsenceRequest[]>([])
const accounts = ref<LeaveAccount[]>([])
const drivers = ref<DriverSummary[]>([])
const loading = ref(true)
const loadError = ref('')
const message = ref('')
const error = ref('')
const busy = ref(false)
const statusFilter = ref<AbsenceStatus | 'ALL'>('ALL')
const driverFilter = ref<number | 'ALL'>('ALL')
const visibleRequests = computed(() => requests.value.filter(item =>
    (statusFilter.value === 'ALL' || item.status === statusFilter.value)
    && (driverFilter.value === 'ALL' || item.driverId === driverFilter.value)))
const visibleAccounts = computed(() => accounts.value.filter(item =>
    driverFilter.value === 'ALL' || item.driverId === driverFilter.value))
const sortedDrivers = computed(() => [...drivers.value].sort((a, b) =>
    a.lastName.localeCompare(b.lastName, 'fr') || a.firstName.localeCompare(b.firstName, 'fr')))

const typeName = ref('')
const typeKind = ref<BalanceKind | ''>('')
const accountDriver = ref<number | ''>('')
const accountKind = ref<BalanceKind>('CP')
const periodStart = ref('')
const periodEnd = ref('')
const newBalance = ref<number | ''>('')
const editing = ref<LeaveAccount | null>(null)
const editedBalance = ref<number | ''>('')
const decisionTarget = ref<AbsenceRequest | null>(null)
const decisionChoice = ref<'APPROVED' | 'REJECTED'>('APPROVED')
const decisionReason = ref('')
const decisionError = ref('')
const deciding = ref(false)
const needsRefresh = ref(false)
const preview = ref<DecisionPreview | null>(null)
const previewLoading = ref(false)
const selectedAccountId = ref<number | ''>('')
const selectedAccount = computed(() => preview.value?.accounts.find(account => account.id === selectedAccountId.value) ?? null)
const balancesNeedRefresh = ref(false)
let previewSequence = 0

async function load() {
    loading.value = true
    loadError.value = ''
    try {
        const [typeData, requestData, accountData, driverData] = await Promise.all([
            getAbsenceTypes(), getAbsenceRequests(), getLeaveAccounts(), getDrivers(),
        ])
        types.value = typeData
        requests.value = requestData
        accounts.value = accountData
        drivers.value = driverData
    } catch (e) {
        loadError.value = getApiErrorMessage(e, 'Impossible de charger la gestion des absences.')
    } finally {
        loading.value = false
    }
}

function clearMessages() {
    message.value = ''
    error.value = ''
}

async function openDecision(item: AbsenceRequest, decision: 'APPROVED' | 'REJECTED') {
    if (needsRefresh.value) return
    clearMessages()
    decisionTarget.value = item
    decisionChoice.value = decision
    decisionReason.value = ''
    decisionError.value = ''
    preview.value = null
    selectedAccountId.value = ''
    const sequence = ++previewSequence
    if (decision !== 'APPROVED') return
    previewLoading.value = true
    try {
        const result = await getDecisionPreview(item.id)
        if (sequence !== previewSequence) return
        preview.value = result
        if (result.balanceKind === 'RC' && result.accounts.length === 1 && result.accounts[0]) {
            selectedAccountId.value = result.accounts[0].id
        }
    } catch (e) {
        if (sequence !== previewSequence) return
        if (isAxiosError(e) && e.response?.status === 409) needsRefresh.value = true
        decisionError.value = getApiErrorMessage(e, 'Impossible de calculer le décompte. Fermez puis réessayez.')
    } finally {
        if (sequence === previewSequence) previewLoading.value = false
    }
}

function closeDecision() {
    if (!deciding.value) {
        decisionTarget.value = null
        previewSequence++
        previewLoading.value = false
    }
}

async function refreshBalances() {
    accounts.value = await getLeaveAccounts()
    balancesNeedRefresh.value = false
}

async function reloadBalances() {
    if (busy.value) return
    busy.value = true
    clearMessages()
    try {
        await refreshBalances()
        message.value = 'Soldes actualisés.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible d’actualiser les soldes.')
    } finally {
        busy.value = false
    }
}

async function refreshRequests() {
    if (deciding.value) return
    deciding.value = true
    clearMessages()
    decisionError.value = ''
    try {
        const [requestData, typeData, accountData] = await Promise.all([
            getAbsenceRequests(), getAbsenceTypes(), getLeaveAccounts(),
        ])
        requests.value = requestData
        types.value = typeData
        accounts.value = accountData
        balancesNeedRefresh.value = false
        decisionTarget.value = null
        needsRefresh.value = false
        message.value = 'Liste des demandes actualisée.'
    } catch (e) {
        const text = getApiErrorMessage(e, 'Impossible d’actualiser les demandes.')
        if (decisionTarget.value) decisionError.value = text
        else error.value = text
    } finally {
        deciding.value = false
    }
}

async function submitDecision() {
    if (deciding.value || needsRefresh.value || !decisionTarget.value) return
    if (decisionChoice.value === 'APPROVED' && (!preview.value || preview.value.days <= 0 || !selectedAccount.value)) return
    deciding.value = true
    decisionError.value = ''
    try {
        const updated = await decideAbsenceRequest(decisionTarget.value.id, decisionChoice.value,
            decisionChoice.value === 'REJECTED' ? decisionReason.value.trim() || null : null,
            decisionChoice.value === 'APPROVED' ? selectedAccount.value?.id ?? null : null,
            decisionChoice.value === 'APPROVED' ? selectedAccount.value?.version ?? null : null)
        requests.value = requests.value.map(item => item.id === updated.id ? updated : item)
        decisionTarget.value = null
        message.value = updated.status === 'APPROVED' ? 'Demande acceptée.' : 'Demande refusée.'
        if (updated.status === 'APPROVED') {
            balancesNeedRefresh.value = true
            try {
                await refreshBalances()
            } catch (e) {
                error.value = getApiErrorMessage(e, 'Demande acceptée, mais impossible d’actualiser les soldes.')
            }
        }
    } catch (e) {
        if (isAxiosError(e) && e.response && e.response.status < 500 && e.response.status !== 409) {
            decisionError.value = getApiErrorMessage(e, 'Impossible de traiter cette demande.')
        } else {
            needsRefresh.value = true
            decisionError.value = isAxiosError(e) && e.response?.status === 409
                ? getApiErrorMessage(e, 'La demande ou le solde a changé. Actualisez la liste.')
                : 'La décision n’a pas pu être confirmée. Actualisez la liste avant de réessayer.'
        }
    } finally {
        deciding.value = false
    }
}

async function associateType(type: AbsenceType, event: Event) {
    const select = event.target
    if (!(select instanceof HTMLSelectElement)) return
    const kind = select.value
    if (busy.value || (kind !== 'CP' && kind !== 'RC')) return
    select.value = ''
    busy.value = true
    clearMessages()
    try {
        const updated = await associateAbsenceTypeBalance(type.id, kind)
        types.value = types.value.map(item => item.id === updated.id ? updated : item)
        message.value = 'Compteur associé au type d’absence.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible d’associer ce compteur.')
    } finally {
        busy.value = false
    }
}

async function addType() {
    if (busy.value || !typeName.value.trim()) return
    busy.value = true
    clearMessages()
    try {
        const created = await createAbsenceType(typeName.value.trim(), typeKind.value || null)
        types.value = [...types.value, created].sort((a, b) => a.name.localeCompare(b.name, 'fr'))
        typeName.value = ''
        typeKind.value = ''
        message.value = 'Type d’absence créé.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible de créer ce type.')
    } finally {
        busy.value = false
    }
}

async function toggleType(type: AbsenceType) {
    if (busy.value) return
    busy.value = true
    clearMessages()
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

async function addAccount() {
    if (busy.value || accountDriver.value === '' || newBalance.value === '') return
    if (accountKind.value === 'CP' && (!periodStart.value || !periodEnd.value || periodStart.value > periodEnd.value)) {
        error.value = 'Renseignez une période CP valide.'
        return
    }
    busy.value = true
    clearMessages()
    try {
        const created = await createLeaveAccount({
            driverId: accountDriver.value, kind: accountKind.value,
            periodStart: accountKind.value === 'CP' ? periodStart.value : null,
            periodEnd: accountKind.value === 'CP' ? periodEnd.value : null,
            balance: Number(newBalance.value),
        })
        accounts.value = [...accounts.value, created]
        accountDriver.value = ''
        periodStart.value = ''
        periodEnd.value = ''
        newBalance.value = ''
        message.value = 'Compteur créé.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible de créer ce compteur.')
    } finally {
        busy.value = false
    }
}

function editBalance(account: LeaveAccount) {
    clearMessages()
    editing.value = account
    editedBalance.value = account.balance
}

async function saveBalance() {
    if (busy.value || !editing.value || editedBalance.value === '') return
    busy.value = true
    clearMessages()
    try {
        const updated = await updateLeaveBalance(editing.value.id, Number(editedBalance.value), editing.value.version)
        accounts.value = accounts.value.map(account => account.id === updated.id ? updated : account)
        editing.value = null
        message.value = 'Solde enregistré.'
    } catch (e) {
        error.value = getApiErrorMessage(e, 'Impossible de modifier ce solde.')
    } finally {
        busy.value = false
    }
}

onMounted(load)
</script>

<template>
    <div class="w-full max-w-6xl space-y-6">
        <header>
            <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Gestion des absences</h1>
            <p class="mt-1 text-sm text-slate-500">Consultez les demandes et gérez les compteurs et types d’absence.</p>
        </header>

        <p v-if="loading" role="status" class="text-sm text-slate-500">Chargement…</p>
        <div v-else-if="loadError" role="alert" class="rounded-xl bg-red-50 p-4 text-sm text-red-700">
            {{ loadError }} <button type="button" class="ml-2 font-semibold underline" @click="load">Réessayer</button>
        </div>
        <template v-else>
            <nav aria-label="Gestion des absences" class="flex flex-wrap gap-2 border-b border-slate-200">
                <button v-for="item in tabs" :key="item.id" type="button"
                    class="border-b-2 px-4 py-3 text-sm font-medium"
                    :class="tab === item.id ? 'border-blue-600 text-blue-700' : 'border-transparent text-slate-500 hover:text-slate-800'"
                    :aria-current="tab === item.id ? 'page' : undefined"
                    @click="tab = item.id; clearMessages()">{{ item.label }}</button>
            </nav>

            <p v-if="message" role="status" class="rounded-lg bg-green-50 p-3 text-sm text-green-700">{{ message }}</p>
            <p v-if="error" role="alert" class="rounded-lg bg-red-50 p-3 text-sm text-red-700">{{ error }}</p>

            <section v-if="tab === 'requests'" class="space-y-4">
                <div class="flex flex-wrap items-end gap-3">
                    <label class="text-sm font-medium text-slate-700">Conducteur
                        <select v-model="driverFilter" class="field mt-1 block">
                            <option value="ALL">Tous les conducteurs</option>
                            <option v-for="driver in sortedDrivers" :key="driver.id" :value="driver.id">{{ driver.lastName }} {{ driver.firstName }}</option>
                        </select>
                    </label>
                    <label class="text-sm font-medium text-slate-700">Statut
                        <select v-model="statusFilter" class="field mt-1 block">
                            <option value="ALL">Tous les statuts</option>
                            <option v-for="(label, status) in statusLabels" :key="status" :value="status">{{ label }}</option>
                        </select>
                    </label>
                    <button class="secondary" type="button" :disabled="deciding" @click="refreshRequests">Actualiser les demandes</button>
                </div>
                <p v-if="needsRefresh" role="status" class="text-sm text-amber-700">Actualisez les demandes avant une nouvelle décision.</p>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600"><tr><th>Conducteur</th><th>Type</th><th>Dates incluses</th><th>Statut</th><th>Demandée le</th><th>Décision</th><th><span class="sr-only">Actions</span></th></tr></thead>
                        <tbody>
                            <tr v-for="item in visibleRequests" :key="item.id" class="border-t border-slate-100">
                                <td>{{ item.driverLastName }} {{ item.driverFirstName }}</td><td>{{ item.absenceTypeName }}</td>
                                <td>{{ formatDate(item.startDate) }} {{ item.startPart === 'MORNING' ? 'matin' : 'après-midi' }}
                                    – {{ formatDate(item.endDate) }} {{ item.endPart === 'MORNING' ? 'matin' : 'après-midi' }}</td>
                                <td>{{ statusLabels[item.status] }}</td><td>{{ formatDateTime(item.createdAt) }}</td>
                                <td>
                                    <span v-if="item.decidedAt">{{ formatDateTime(item.decidedAt) }}</span>
                                    <span v-else>—</span>
                                    <p v-if="item.decidedByLogin" class="mt-1 text-slate-500">Par {{ item.decidedByLogin }}</p>
                                    <p v-if="item.decisionReason" class="mt-1 text-slate-500">{{ item.decisionReason }}</p>
                                    <p v-if="item.debitedDays != null" class="mt-1 text-slate-500">
                                        {{ formatNumber(item.debitedDays, ' j') }} déduit(s) du compteur n° {{ item.debitedAccountId }}
                                    </p>
                                </td>
                                <td>
                                    <div v-if="item.status === 'PENDING'" class="flex gap-2">
                                        <button type="button" class="primary" :aria-label="`Accepter la demande de ${item.driverFirstName} ${item.driverLastName}`"
                                            :disabled="needsRefresh" @click="openDecision(item, 'APPROVED')">Accepter</button>
                                        <button type="button" class="secondary" :aria-label="`Refuser la demande de ${item.driverFirstName} ${item.driverLastName}`"
                                            :disabled="needsRefresh" @click="openDecision(item, 'REJECTED')">Refuser</button>
                                    </div>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                    <p v-if="!visibleRequests.length" class="p-5 text-sm text-slate-500">Aucune demande à afficher.</p>
                </div>
                <p class="text-sm text-slate-500">L’acceptation débite le compteur sélectionné. Les trajets affectés ne sont pas contrôlés.</p>
            </section>

            <section v-else-if="tab === 'balances'" class="space-y-4">
                <div class="rounded-xl border border-slate-200 bg-white p-5">
                    <h2 class="font-semibold text-slate-900">Créer un compteur</h2>
                    <p class="mt-1 text-sm text-slate-500">Soldes en jours ; les valeurs négatives et les demi-journées sont acceptées.</p>
                    <form class="mt-4 flex flex-wrap items-end gap-3" @submit.prevent="addAccount">
                        <label class="label">Conducteur
                            <select v-model="accountDriver" class="field" required>
                                <option disabled value="">Sélectionner</option>
                                <option v-for="driver in sortedDrivers" :key="driver.id" :value="driver.id">{{ driver.lastName }} {{ driver.firstName }}</option>
                            </select>
                        </label>
                        <label class="label">Compteur
                            <select v-model="accountKind" class="field"><option value="CP">CP</option><option value="RC">RC</option></select>
                        </label>
                        <template v-if="accountKind === 'CP'">
                            <label class="label">Début de période<input v-model="periodStart" class="field" type="date" required /></label>
                            <label class="label">Fin de période<input v-model="periodEnd" class="field" type="date" :min="periodStart || undefined" required /></label>
                        </template>
                        <label class="label">Solde (jours)<input v-model.number="newBalance" class="field w-32" type="number" step="0.01" min="-9999999.99" max="9999999.99" required /></label>
                        <button class="primary" type="submit" :disabled="busy">Créer</button>
                    </form>
                </div>
                <div v-if="balancesNeedRefresh" role="alert" class="rounded-lg bg-amber-50 p-3 text-sm text-amber-800">
                    Les soldes affichés ne sont plus à jour.
                    <button class="ml-2 font-semibold underline" type="button" :disabled="busy" @click="reloadBalances">Actualiser les soldes</button>
                </div>
                <label class="label max-w-xs">Conducteur
                    <select v-model="driverFilter" class="field">
                        <option value="ALL">Tous les conducteurs</option>
                        <option v-for="driver in sortedDrivers" :key="driver.id" :value="driver.id">{{ driver.lastName }} {{ driver.firstName }}</option>
                    </select>
                </label>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600"><tr><th>Conducteur</th><th>Compteur</th><th>Période CP</th><th>Solde</th><th><span class="sr-only">Action</span></th></tr></thead>
                        <tbody>
                            <tr v-for="account in visibleAccounts" :key="account.id" class="border-t border-slate-100">
                                <td>{{ account.driverLastName }} {{ account.driverFirstName }}</td><td>{{ account.kind }}</td>
                                <td>{{ account.kind === 'CP' ? `${formatDate(account.periodStart)} – ${formatDate(account.periodEnd)}` : 'Sans période' }}</td>
                                <td>
                                    <form v-if="editing?.id === account.id" class="flex items-center gap-2" @submit.prevent="saveBalance">
                                        <input v-model.number="editedBalance" aria-label="Nouveau solde en jours" class="field w-28" type="number" step="0.01" min="-9999999.99" max="9999999.99" required />
                                        <button class="primary" type="submit" :disabled="busy || balancesNeedRefresh">Enregistrer</button>
                                        <button class="secondary" type="button" :disabled="busy" @click="editing = null">Annuler</button>
                                    </form>
                                    <span v-else>{{ formatNumber(account.balance, ' j') }}</span>
                                </td>
                                <td><button v-if="editing?.id !== account.id" class="secondary" type="button" :disabled="busy || balancesNeedRefresh" @click="editBalance(account)">Modifier</button></td>
                            </tr>
                        </tbody>
                    </table>
                    <p v-if="!visibleAccounts.length" class="p-5 text-sm text-slate-500">Aucun compteur à afficher.</p>
                </div>
            </section>

            <section v-else class="space-y-4">
                <div class="rounded-xl border border-slate-200 bg-white p-5">
                    <h2 class="font-semibold text-slate-900">Créer un type d’absence</h2>
                    <p class="mt-1 text-sm text-slate-500">Un compteur CP ou RC doit être associé pour accepter une demande.</p>
                    <form class="mt-4 flex flex-wrap items-end gap-3" @submit.prevent="addType">
                        <label class="label">Libellé<input v-model="typeName" class="field" type="text" maxlength="100" required /></label>
                        <label class="label">Compteur associé
                            <select v-model="typeKind" class="field"><option value="">Aucun</option><option value="CP">CP</option><option value="RC">RC</option></select>
                        </label>
                        <button class="primary" type="submit" :disabled="busy || !typeName.trim()">Créer</button>
                    </form>
                </div>
                <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white">
                    <table class="w-full text-left text-sm">
                        <thead class="bg-slate-50 text-slate-600"><tr><th>Type</th><th>Compteur associé</th><th>Statut</th><th><span class="sr-only">Action</span></th></tr></thead>
                        <tbody>
                            <tr v-for="type in types" :key="type.id" class="border-t border-slate-100">
                                <td>{{ type.name }}</td>
                                <td>
                                    <span v-if="type.balanceKind">{{ type.balanceKind }}</span>
                                    <select v-else class="field" :aria-label="`Associer un compteur à ${type.name}`" :disabled="busy"
                                        value="" @change="associateType(type, $event)">
                                        <option value="" disabled>Associer un compteur</option><option value="CP">CP</option><option value="RC">RC</option>
                                    </select>
                                </td>
                                <td>{{ type.active ? 'Actif' : 'Inactif' }}</td>
                                <td><button class="secondary" type="button" :disabled="busy" @click="toggleType(type)">{{ type.active ? 'Désactiver' : 'Réactiver' }}</button></td>
                            </tr>
                        </tbody>
                    </table>
                    <p v-if="!types.length" class="p-5 text-sm text-slate-500">Aucun type d’absence créé.</p>
                </div>
            </section>
        </template>
        <AppModal :show="decisionTarget !== null" panel-class="max-w-lg" @close="closeDecision">
            <form v-if="decisionTarget" class="space-y-4" @submit.prevent="submitDecision">
                <h2 class="text-lg font-semibold text-slate-900">{{ decisionChoice === 'APPROVED' ? 'Accepter la demande' : 'Refuser la demande' }}</h2>
                <p class="text-sm text-slate-600">
                    {{ decisionTarget.driverFirstName }} {{ decisionTarget.driverLastName }} · {{ decisionTarget.absenceTypeName }}<br />
                    Du {{ formatDate(decisionTarget.startDate) }} {{ decisionTarget.startPart === 'MORNING' ? 'matin' : 'après-midi' }}
                    au {{ formatDate(decisionTarget.endDate) }} {{ decisionTarget.endPart === 'MORNING' ? 'matin' : 'après-midi' }}
                </p>
                <label v-if="decisionChoice === 'REJECTED'" class="label">
                    Motif du refus (facultatif, visible par le conducteur)
                    <textarea v-model="decisionReason" class="field resize-y" rows="3" maxlength="500" :disabled="deciding || needsRefresh" />
                </label>
                <template v-else>
                    <p v-if="previewLoading" role="status" class="text-sm text-slate-500">Calcul du décompte…</p>
                    <template v-else-if="preview">
                        <p class="text-sm text-slate-700">
                            Décompte : <strong>{{ formatNumber(preview.days, ' jour(s)') }}</strong>,
                            hors week-ends et jours fériés métropolitains.
                        </p>
                        <p v-if="preview.days <= 0" class="text-sm text-red-700">Aucun jour ouvré : cette demande ne peut pas être acceptée.</p>
                        <p v-else-if="!preview.balanceKind" class="text-sm text-red-700">Associez un compteur à ce type d’absence avant de l’accepter.</p>
                        <p v-else-if="!preview.accounts.length" class="text-sm text-red-700">Aucun compteur {{ preview.balanceKind }} renseigné pour ce conducteur.</p>
                        <label v-else-if="preview.balanceKind === 'CP'" class="label">
                            Compteur CP à débiter
                            <select v-model="selectedAccountId" class="field" required :disabled="deciding">
                                <option value="" disabled>Choisir une période</option>
                                <option v-for="account in preview.accounts" :key="account.id" :value="account.id">
                                    {{ formatDate(account.periodStart) }} – {{ formatDate(account.periodEnd) }} · {{ formatNumber(account.balance, ' j') }}
                                </option>
                            </select>
                        </label>
                        <p v-else-if="selectedAccount" class="text-sm text-slate-700">Compteur RC : {{ formatNumber(selectedAccount.balance, ' j') }}</p>
                        <p v-if="selectedAccount && preview.days > 0" class="text-sm text-slate-700">
                            Solde après débit : <strong>{{ formatNumber(selectedAccount.balance - preview.days, ' j') }}</strong>
                            <span v-if="selectedAccount.balance - preview.days < 0" class="text-amber-700"> (solde négatif)</span>
                        </p>
                        <p class="text-sm text-slate-500">Les trajets affectés ne sont pas vérifiés.</p>
                    </template>
                </template>
                <p v-if="decisionError" role="alert" class="rounded-lg bg-red-50 p-3 text-sm text-red-700">{{ decisionError }}</p>
                <div class="flex flex-wrap justify-end gap-2">
                    <button class="secondary" type="button" :disabled="deciding" @click="closeDecision">Fermer</button>
                    <button v-if="needsRefresh" class="primary" type="button" :disabled="deciding" @click="refreshRequests">Actualiser les demandes</button>
                    <button v-else class="primary" type="submit"
                        :disabled="deciding || previewLoading || (decisionChoice === 'APPROVED' && (!preview || preview.days <= 0 || !selectedAccount))">
                        {{ deciding ? 'Enregistrement…' : 'Confirmer' }}
                    </button>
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
